-- Scope online licenses by product while preserving all existing WAS rows and RPC callers.
-- Macrodiv keys use the MCR- prefix; plaintext keys are never stored.

alter table public.online_licenses
    add column if not exists product_code text not null default 'was';

alter table public.online_licenses
    drop constraint if exists online_licenses_product_code_check;
alter table public.online_licenses
    add constraint online_licenses_product_code_check
    check (product_code in ('was', 'macrodiv'));

create index if not exists online_licenses_product_status_expires_at_idx
    on public.online_licenses (product_code, status, expires_at);

create or replace function public.issue_license_for_product(
    p_key_hash text,
    p_plan_code text,
    p_product_code text
)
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
    if p_product_code is null or p_product_code not in ('was', 'macrodiv') then
        raise exception 'invalid_product';
    end if;

    case p_plan_code
        when 'T7' then v_days := 7; v_months := 0;
        when 'M1' then v_days := 0; v_months := 1;
        when 'M3' then v_days := 0; v_months := 3;
        when 'M6' then v_days := 0; v_months := 6;
        when 'M12' then v_days := 0; v_months := 12;
        else raise exception 'invalid_plan';
    end case;

    insert into public.online_licenses (
        key_hash, product_code, plan_code, status, duration_days, duration_months
    )
    values (p_key_hash, p_product_code, p_plan_code, 'issued', v_days, v_months)
    returning * into v_row;

    return pg_catalog.jsonb_build_object(
        'id', v_row.id,
        'product_code', v_row.product_code,
        'plan_code', v_row.plan_code,
        'status', v_row.status,
        'issued_at', v_row.issued_at,
        'activated_at', v_row.activated_at,
        'expires_at', v_row.expires_at
    );
end;
$$;

-- Preserve the legacy WAS RPC name and signature.
create or replace function public.issue_license(p_key_hash text, p_plan_code text)
returns jsonb
language sql
security definer
set search_path = ''
as $$
    select public.issue_license_for_product(p_key_hash, p_plan_code, 'was');
$$;

create or replace function public.issue_license_macrodiv(p_key_hash text, p_plan_code text)
returns jsonb
language sql
security definer
set search_path = ''
as $$
    select public.issue_license_for_product(p_key_hash, p_plan_code, 'macrodiv');
$$;

create or replace function public.revoke_license_for_product(
    p_key_hash text,
    p_product_code text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_row public.online_licenses%rowtype;
begin
    if p_key_hash is null or p_key_hash !~ '^[0-9a-f]{64}$' then
        raise exception 'invalid_key_hash';
    end if;
    if p_product_code is null or p_product_code not in ('was', 'macrodiv') then
        raise exception 'invalid_product';
    end if;

    update public.online_licenses
       set status = 'revoked',
           updated_at = pg_catalog.clock_timestamp()
     where key_hash = p_key_hash
       and product_code = p_product_code
       and status in ('issued', 'active')
     returning * into v_row;

    if not found then
        return pg_catalog.jsonb_build_object(
            'ok', false, 'status', 'not_found', 'product_code', p_product_code
        );
    end if;
    return pg_catalog.jsonb_build_object(
        'ok', true, 'status', v_row.status, 'product_code', v_row.product_code
    );
end;
$$;

-- Keep old WAS revoke callers scoped to WAS instead of exposing cross-product revocation.
create or replace function public.revoke_license(p_key_hash text)
returns jsonb
language sql
security definer
set search_path = ''
as $$
    select public.revoke_license_for_product(p_key_hash, 'was');
$$;

create or replace function public.revoke_license_macrodiv(p_key_hash text)
returns jsonb
language sql
security definer
set search_path = ''
as $$
    select public.revoke_license_for_product(p_key_hash, 'macrodiv');
$$;

-- Replace the old two-argument function with a product-aware signature. Its default preserves
-- SQL/PostgREST clients that still send only key_hash and plan_code (they remain scoped to WAS).
drop function if exists public.validate_license(text, text, text);
drop function if exists public.validate_license(text, text);
create function public.validate_license(
    p_key_hash text,
    p_plan_code text,
    p_product_code text default 'was'
)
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

    if p_plan_code is null or p_plan_code not in ('T7', 'M1', 'M3', 'M6', 'M12')
       or p_product_code is null or p_product_code not in ('was', 'macrodiv') then
        return pg_catalog.jsonb_build_object(
            'valid', false, 'status', 'invalid', 'server_now', pg_catalog.clock_timestamp()
        );
    end if;

    select * into v_row
      from public.online_licenses
     where key_hash = p_key_hash
       and product_code = p_product_code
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
            'product_code', v_row.product_code,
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
        'product_code', v_row.product_code,
        'plan_code', v_row.plan_code,
        'issued_at', v_row.issued_at,
        'activated_at', v_row.activated_at,
        'expires_at', v_row.expires_at,
        'server_now', v_now
    );
end;
$$;

revoke all on function public.issue_license_for_product(text, text, text) from public, anon, authenticated;
revoke all on function public.issue_license(text, text) from public, anon, authenticated;
revoke all on function public.issue_license_macrodiv(text, text) from public, anon, authenticated;
revoke all on function public.revoke_license_for_product(text, text) from public, anon, authenticated;
revoke all on function public.revoke_license(text) from public, anon, authenticated;
revoke all on function public.revoke_license_macrodiv(text) from public, anon, authenticated;
revoke all on function public.validate_license(text, text, text) from public, anon, authenticated;

grant execute on function public.issue_license_for_product(text, text, text) to service_role;
grant execute on function public.issue_license(text, text) to service_role;
grant execute on function public.issue_license_macrodiv(text, text) to service_role;
grant execute on function public.revoke_license_for_product(text, text) to service_role;
grant execute on function public.revoke_license(text) to service_role;
grant execute on function public.revoke_license_macrodiv(text) to service_role;
grant execute on function public.validate_license(text, text, text) to service_role;

notify pgrst, 'reload schema';
