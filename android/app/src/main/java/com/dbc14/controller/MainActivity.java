package com.dbc14.controller;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity implements NetClient.Listener {

    static final int DEFAULT_PORT = 7714;

    private NetClient net;
    private GamepadView pad;
    private TextView status;
    private Button connectBtn;
    private SharedPreferences prefs;
    private boolean wantConnected;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("dbc14", MODE_PRIVATE);
        net = new NetClient(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(12, 40, 24));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad8 = dp(8);
        bar.setPadding(pad8, dp(2), pad8, dp(2));
        bar.setBackgroundColor(Color.rgb(6, 26, 14));

        TextView title = new TextView(this);
        title.setText("DBC14 Controller");
        title.setTextColor(Color.rgb(240, 220, 160));
        title.setTextSize(14);
        title.setPadding(0, 0, pad8 * 2, 0);
        bar.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(12);
        status.setSingleLine(true);
        bar.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button settings = smallButton("Settings");
        settings.setOnClickListener(v -> showSettings());
        bar.addView(settings);

        connectBtn = smallButton("Connect");
        connectBtn.setOnClickListener(v -> {
            if (wantConnected) disconnect(); else connect();
        });
        bar.addView(connectBtn);

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));

        pad = new GamepadView(this, net);
        root.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        onStatus(false, "Not connected - tap Connect");
        hideSystemUi();
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(10), 0, dp(10), 0);
        return b;
    }

    private String host() { return prefs.getString("host", "127.0.0.1"); }
    private int port() { return prefs.getInt("port", DEFAULT_PORT); }

    private void connect() {
        wantConnected = true;
        connectBtn.setText("Disconnect");
        net.start(host(), port());
    }

    private void disconnect() {
        wantConnected = false;
        connectBtn.setText("Connect");
        net.stop();
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);

        TextView help = new TextView(this);
        help.setText("USB cable (ADB) mode: keep 127.0.0.1\n"
                + "USB tethering / Wi-Fi mode: enter the PC IP shown in the PC app");
        help.setTextSize(13);
        box.addView(help);

        final EditText hostEt = new EditText(this);
        hostEt.setHint("PC IP address");
        hostEt.setText(host());
        hostEt.setSingleLine(true);
        hostEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(hostEt);

        final EditText portEt = new EditText(this);
        portEt.setHint("Port");
        portEt.setText(String.valueOf(port()));
        portEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(portEt);

        new AlertDialog.Builder(this)
                .setTitle("Connection settings")
                .setView(box)
                .setPositiveButton("Save & Connect", (d, w) -> {
                    int p;
                    try { p = Integer.parseInt(portEt.getText().toString().trim()); }
                    catch (Exception e) { p = DEFAULT_PORT; }
                    String h = hostEt.getText().toString().trim();
                    if (h.isEmpty()) h = "127.0.0.1";
                    prefs.edit().putString("host", h).putInt("port", p).apply();
                    connect();
                })
                .setNeutralButton("USB (127.0.0.1)", (d, w) -> {
                    prefs.edit().putString("host", "127.0.0.1").apply();
                    connect();
                })
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> hideSystemUi())
                .show();
    }

    @Override
    public void onStatus(final boolean connected, final String message) {
        runOnUiThread(() -> {
            status.setText((connected ? "● " : "○ ") + message);
            status.setTextColor(connected ? Color.rgb(120, 230, 120) : Color.rgb(255, 170, 120));
            pad.setConnected(connected);
        });
    }

    private void hideSystemUi() {
        View d = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN;
        if (Build.VERSION.SDK_INT >= 19) flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        d.setSystemUiVisibility(flags);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wantConnected) net.start(host(), port());
    }

    @Override
    protected void onPause() {
        super.onPause();
        pad.releaseAll();
        net.stop();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
