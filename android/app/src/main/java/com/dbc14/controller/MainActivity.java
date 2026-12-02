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

public class MainActivity extends Activity implements NetClient.Listener, GamepadView.EditListener {

    static final int DEFAULT_PORT = 7714;

    private NetClient net;
    private GamepadView pad;
    private TextView status;
    private Button connectBtn;
    private SharedPreferences prefs;
    private boolean wantConnected;
    private LinearLayout playBar, editBar;
    private TextView editInfo;
    private Button hideBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("dbc14", MODE_PRIVATE);
        net = new NetClient(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(12, 40, 24));

        // ---- normal bar
        playBar = newBar();

        TextView title = new TextView(this);
        title.setText("DBC14 Controller");
        title.setTextColor(Color.rgb(240, 220, 160));
        title.setTextSize(14);
        title.setPadding(0, 0, dp(16), 0);
        playBar.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(12);
        status.setSingleLine(true);
        playBar.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button layoutBtn = smallButton("Layout");
        layoutBtn.setOnClickListener(v -> setEdit(true));
        playBar.addView(layoutBtn);

        Button settings = smallButton("Settings");
        settings.setOnClickListener(v -> showSettings());
        playBar.addView(settings);

        connectBtn = smallButton("Connect");
        connectBtn.setOnClickListener(v -> {
            if (wantConnected) disconnect(); else connect();
        });
        playBar.addView(connectBtn);

        // ---- layout editor bar
        editBar = newBar();
        editInfo = new TextView(this);
        editInfo.setTextColor(Color.rgb(255, 230, 90));
        editInfo.setTextSize(12);
        editInfo.setSingleLine(true);
        editBar.addView(editInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button smaller = smallButton("\u2212 Size");
        smaller.setOnClickListener(v -> pad.scaleSelected(1f / 1.1f));
        editBar.addView(smaller);
        Button bigger = smallButton("+ Size");
        bigger.setOnClickListener(v -> pad.scaleSelected(1.1f));
        editBar.addView(bigger);
        hideBtn = smallButton("Hide");
        hideBtn.setOnClickListener(v -> pad.toggleSelectedVisible());
        editBar.addView(hideBtn);
        Button label = smallButton("Label");
        label.setOnClickListener(v -> editLabel());
        editBar.addView(label);
        Button reset = smallButton("Reset");
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Reset layout?")
                .setMessage("Sab buttons default jagah aur size par wapas aa jayenge.")
                .setPositiveButton("Reset", (d, w) -> pad.resetLayout())
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> hideSystemUi())
                .show());
        editBar.addView(reset);
        Button done = smallButton("Done");
        done.setOnClickListener(v -> setEdit(false));
        editBar.addView(done);
        editBar.setVisibility(View.GONE);

        root.addView(playBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        root.addView(editBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));

        pad = new GamepadView(this, net, getSharedPreferences("dbc14_layout", MODE_PRIVATE));
        pad.setEditListener(this);
        root.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        onStatus(false, "Not connected - tap Connect");
        hideSystemUi();
    }

    private LinearLayout newBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(2), dp(8), dp(2));
        bar.setBackgroundColor(Color.rgb(6, 26, 14));
        return bar;
    }

    private void setEdit(boolean on) {
        pad.setEditMode(on);
        playBar.setVisibility(on ? View.GONE : View.VISIBLE);
        editBar.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onSelectionChanged(String name, boolean visible) {
        editInfo.setText(name == null
                ? "Kisi button/joystick ko tap karo, phir kheench ke le jao (2 ungli = size)"
                : "Selected: " + name + "  \u2022 drag = move, pinch = size");
        hideBtn.setText(visible ? "Hide" : "Show");
    }

    private void editLabel() {
        if (!pad.isEditMode()) return;
        if (!pad.hasSelection()) {
            android.widget.Toast.makeText(this, "Pehle koi button tap karke select karo", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String cur = pad.selectedLabel();
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("e.g. Loft, Defend, Run");
        if (cur != null) et.setText(cur);
        new AlertDialog.Builder(this)
                .setTitle("Button ka label")
                .setMessage("Khali chhodo to default label wapas aa jayega.")
                .setView(et)
                .setPositiveButton("Save", (d, w) -> pad.setSelectedLabel(et.getText().toString()))
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> hideSystemUi())
                .show();
    }

    @Override
    public void onBackPressed() {
        if (pad.isEditMode()) setEdit(false); else super.onBackPressed();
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
