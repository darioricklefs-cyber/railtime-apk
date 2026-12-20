package de.ricklefs.railtime;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(GoogleDocScannerPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
