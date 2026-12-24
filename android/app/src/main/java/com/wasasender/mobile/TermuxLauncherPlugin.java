package com.wasasender.mobile;

import android.content.Intent;
import android.content.pm.PackageManager;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "TermuxLauncher")
public class TermuxLauncherPlugin extends Plugin {
    private static final String TERMUX_INTENT_URI = "intent://#Intent;package=com.termux;end";

    @PluginMethod
    public void openTermux(PluginCall call) {
        try {
            Intent parsedIntent = Intent.parseUri(TERMUX_INTENT_URI, Intent.URI_INTENT_SCHEME);
            String packageName = parsedIntent.getPackage();
            PackageManager packageManager = getContext().getPackageManager();
            Intent launchIntent = packageManager.getLaunchIntentForPackage(packageName);
            if (launchIntent == null) {
                launchIntent = parsedIntent;
                launchIntent.setPackage(packageName);
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (launchIntent.resolveActivity(packageManager) == null) {
                call.reject("Termux não está instalado ou não possui uma Activity inicializável.");
                return;
            }
            getContext().startActivity(launchIntent);
            call.resolve();
        } catch (Exception exception) {
            call.reject("Não foi possível abrir o Termux: " + exception.getMessage(), exception);
        }
    }
}
