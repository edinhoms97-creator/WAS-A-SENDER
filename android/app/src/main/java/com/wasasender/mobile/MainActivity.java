package com.wasasender.mobile;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(TermuxLauncherPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
