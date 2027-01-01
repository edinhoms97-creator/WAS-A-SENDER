-- Historical idempotent restore of the backend-only license RPC contract.
-- Kept locally to reconcile this project's existing migration history.
-- WAS A SENDER online licenses.
-- Plaintext license keys are never stored. Only SHA-256 hashes are persisted.
-- Keep the pre-existing legacy public.licenses table untouched; its columns are incompatible.
create table if not exists public.online_licenses (
    id uuid primary key default gen_random_uuid(),
    key_hash text not null unique check (key_hash ~ '^[0-9a-f]{64}$'),
    plan_code text not null check (plan_code in ('T7', 'M1', 'M3', 'M6', 'M12')),
    status text not null default 'issued' check (status in ('issued', 'active', 'expired', 'revoked')),
    issued_at timestamptz not null default pg_catalog.clock_timestamp(),
    activated_at timestamptz,
    expires_at timestamptz,
    duration_days integer not null,
    duration_months integer not null,
    last_validated_at timestamptz,
    updated_at timestamptz not null default pg_catalog.clock_timestamp(),
    constraint online_licenses_plan_duration_check check (
        (plan_code = 'T7' and duration_days = 7 and duration_months = 0) or
        (plan_code = 'M1' and duration_days = 0 and duration_months = 1) or
        (plan_code = 'M3' and duration_days = 0 and duration_months = 3) or
        (plan_code = 'M6' and duration_days = 0 and duration_months = 6) or
        (plan_code = 'M12' and duration_days = 0 and duration_months = 12)
    ),
    constraint online_licenses_lifecycle_check check (
        (status = 'issued' and activated_at is null and expires_at is null) or
        (status in ('active', 'expired') and activated_at is not null and expires_at is not null) or
        status = 'revoked'
    )
);

create index if not exists online_licenses_status_expires_at_idx
    on public.online_licenses (status, expires_at);

alter table public.online_licenses enable row level security;
revoke all on table public.online_licenses from public, anon, authenticated;
grant select, insert, update on table public.online_licenses to service_role;

create or replace function public.issue_license(p_key_hash text, p_plan_code text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_row public.online_licenses%rowtype;
    v_days integer;
    v_months integer;
begin
    if p_key_hash is null or p_key_hash !~ '^[0-9a-f]{64}$' then
        raise exception 'invalid_key_hash';
    end if;

    case p_plan_code
        when 'T7' then v_days := 7; v_months := 0;
        when 'M1' then v_days := 0; v_months := 1;
        when 'M3' then v_days := 0; v_months := 3;
        when 'M6' then v_days := 0; v_months := 6;
        when 'M12' then v_days := 0; v_months := 12;
        else raise exception 'invalid_plan';
    end case;

    insert into public.online_licenses (key_hash, plan_code, status, duration_days, duration_months)
    values (p_key_hash, p_plan_code, 'issued', v_days, v_months)
    returning * into v_row;

    return pg_catalog.jsonb_build_object(
        'id', v_row.id,
        'plan_code', v_row.plan_code,
        'status', v_row.status,
        'issued_at', v_row.issued_at,
        'activated_at', v_row.activated_at,
        'expires_at', v_row.expires_at
    );
end;
$$;

create or replace function public.validate_license(p_key_hash text, p_plan_code text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_row public.online_licenses%rowtype;
    v_now timestamptz;
    v_valid boolean := false;
begin
    if p_key_hash is null or p_key_hash !~ '^[0-9a-f]{64}$' then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'invalid', 'server_now', pg_catalog.clock_timestamp()
        );
    end if;

    if p_plan_code is null or p_plan_code not in ('T7', 'M1', 'M3', 'M6', 'M12') then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'invalid', 'server_now', pg_catalog.clock_timestamp()
        );
    end if;

    select * into v_row
      from public.online_licenses
     where key_hash = p_key_hash
     for update;

    -- Capture time after any row-lock wait so a response can never validate against a stale clock.
    v_now := pg_catalog.clock_timestamp();

    if not found then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'not_found', 'server_now', v_now
        );
    end if;

    if v_row.plan_code <> p_plan_code then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'invalid', 'server_now', v_now
        );
    end if;

    if v_row.status = 'revoked' then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'revoked',
            'plan_code', v_row.plan_code,
            'issued_at', v_row.issued_at,
            'activated_at', v_row.activated_at,
            'expires_at', v_row.expires_at,
            'server_now', v_now
        );
    end if;

    if v_row.status = 'issued' then
        v_row.activated_at := v_now;
        v_row.expires_at := case v_row.plan_code
            when 'T7' then v_now + pg_catalog.make_interval(days => v_row.duration_days)
            else ((v_now at time zone 'UTC') + pg_catalog.make_interval(months => v_row.duration_months)) at time zone 'UTC'
        end;
        v_row.status := 'active';
        v_row.updated_at := v_now;
    elsif v_row.status = 'active' and v_row.expires_at <= v_now then
        v_row.status := 'expired';
        v_row.updated_at := v_now;
    end if;

    if v_row.status = 'active' and v_row.expires_at > v_now then
        v_valid := true;
    end if;

    update public.online_licenses
       set status = v_row.status,
           activated_at = v_row.activated_at,
           expires_at = v_row.expires_at,
           last_validated_at = v_now,
           updated_at = v_row.updated_at
     where id = v_row.id;

    return pg_catalog.jsonb_build_object(
        'valid', v_valid,
        'status', v_row.status,
        'plan_code', v_row.plan_code,
        'issued_at', v_row.issued_at,
        'activated_at', v_row.activated_at,
        'expires_at', v_row.expires_at,
        'server_now', v_now
    );
end;
$$;

create or replace function public.revoke_license(p_key_hash text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_row public.online_licenses%rowtype;
begin
    update public.online_licenses
       set status = 'revoked',
           updated_at = pg_catalog.clock_timestamp()
     where key_hash = p_key_hash
       and status in ('issued', 'active')
     returning * into v_row;

    if not found then
        return pg_catalog.jsonb_build_object('ok', false, 'status', 'not_found');
    end if;
    return pg_catalog.jsonb_build_object('ok', true, 'status', v_row.status);
end;
$$;

revoke all on function public.issue_license(text, text) from public, anon, authenticated;
revoke all on function public.validate_license(text, text) from public, anon, authenticated;
revoke all on function public.revoke_license(text) from public, anon, authenticated;
grant execute on function public.issue_license(text, text) to service_role;
grant execute on function public.validate_license(text, text) to service_role;
grant execute on function public.revoke_license(text) to service_role;

notify pgrst, 'reload schema';
