package com.example.btcar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 连接页：列出手机里“已配对”的蓝牙设备，选中 HC-05 后建立连接并进入控制台。
 *
 * 为什么只列已配对设备？
 * - HC-05 需要先在系统蓝牙里输入 PIN 配对（1234 / 0000），这一步交给系统最省事；
 * - 主动扫描需要定位权限且各家 ROM 行为不一致，比赛现场容易出岔子；
 * - 已配对设备列表在 Android 12+ 只需要“附近的设备”一个运行时权限，最稳。
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_BT_CONNECT = 100;

    private final List<String> deviceLabels = new ArrayList<>();
    private final List<BluetoothDevice> deviceList = new ArrayList<>();

    private BluetoothAdapter adapter;
    private ArrayAdapter<String> listAdapter;
    private TextView tvStatus;
    private Button btnConnect;
    private Button btnDisconnect;
    private int selectedIndex = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        ListView lvDevices = findViewById(R.id.lvDevices);
        Button btnRefresh = findViewById(R.id.btnRefresh);
        btnConnect = findViewById(R.id.btnConnect);
        btnDisconnect = findViewById(R.id.btnDisconnect);

        adapter = BluetoothAdapter.getDefaultAdapter();

        listAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, deviceLabels);
        lvDevices.setAdapter(listAdapter);
        lvDevices.setOnItemClickListener((parent, view, position, id) -> {
            selectedIndex = position;
            tvStatus.setText("已选择：" + deviceLabels.get(position).replace('\n', ' '));
        });

        btnRefresh.setOnClickListener(v -> loadBondedDevices());
        btnConnect.setOnClickListener(v -> connect());
        btnDisconnect.setOnClickListener(v -> {
            BtLink.get().disconnect();
            tvStatus.setText("已断开连接");
            updateUi();
        });

        if (adapter == null) {
            tvStatus.setText("这台设备不支持蓝牙");
            btnConnect.setEnabled(false);
            btnRefresh.setEnabled(false);
        } else if (!hasConnectPermission()) {
            requestBtPermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null && hasConnectPermission()) {
            loadBondedDevices();
        }
        updateUi();
    }

    @SuppressLint("MissingPermission")
    private void loadBondedDevices() {
        if (adapter == null) {
            return;
        }
        if (!hasConnectPermission()) {
            requestBtPermission();
            return;
        }

        if (!adapter.isEnabled()) {
            tvStatus.setText("手机蓝牙没打开，请先打开蓝牙再点“刷新列表”");
        }

        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        BluetoothDevice previous = (selectedIndex >= 0 && selectedIndex < deviceList.size())
                ? deviceList.get(selectedIndex) : null;

        deviceLabels.clear();
        deviceList.clear();
        selectedIndex = -1;

        for (BluetoothDevice device : bonded) {
            deviceList.add(device);
            deviceLabels.add(safeName(device) + "\n" + safeAddress(device));
            if (previous != null && previous.equals(device)) {
                selectedIndex = deviceList.size() - 1;
            }
        }
        listAdapter.notifyDataSetChanged();

        if (deviceList.isEmpty()) {
            tvStatus.setText("没有已配对设备。请到 系统设置 → 蓝牙 里先配对 HC-05（PIN 1234 或 0000）");
        } else if (selectedIndex < 0) {
            tvStatus.setText("找到 " + deviceList.size() + " 个已配对设备，点选 HC-05");
        }
    }

    private void connect() {
        if (adapter == null) {
            return;
        }
        if (!hasConnectPermission()) {
            requestBtPermission();
            return;
        }
        if (!adapter.isEnabled()) {
            Toast.makeText(this, "请先打开手机蓝牙", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selectedIndex < 0 || selectedIndex >= deviceList.size()) {
            Toast.makeText(this, "请先点选要连接的 HC-05", Toast.LENGTH_SHORT).show();
            return;
        }

        // 已经连上同一个模块时，直接进控制台，不重复握手
        if (BtLink.get().isConnected()) {
            startActivity(new Intent(this, ControlActivity.class));
            return;
        }

        BluetoothDevice device = deviceList.get(selectedIndex);
        tvStatus.setText("正在连接 " + safeName(device) + " ...");
        btnConnect.setEnabled(false);

        BtLink.get().connect(device, (ok, message) -> {
            btnConnect.setEnabled(true);
            tvStatus.setText(message);
            if (ok) {
                startActivity(new Intent(this, ControlActivity.class));
            } else {
                Toast.makeText(this, "连接失败：确认 HC-05 已上电、未被其他手机占用", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void updateUi() {
        boolean connected = BtLink.get().isConnected();
        btnDisconnect.setEnabled(connected);
        btnConnect.setText(connected ? "进入控制台" : "连接并进入控制台");
        if (connected) {
            tvStatus.setText("已连接：" + BtLink.get().getDeviceName());
        } else if (tvStatus.getText().toString().startsWith("已连接")) {
            // 从控制台返回时发现连接已经掉了（对方掉电、走远），给个明确提示
            tvStatus.setText("连接已断开，请重新连接 HC-05");
        }
    }

    private boolean hasConnectPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true; // Android 11 及以下：BLUETOOTH 是安装期权限
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBtPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT_CONNECT);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT_CONNECT) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadBondedDevices();
            } else {
                tvStatus.setText("缺少“附近的设备”权限，无法连接蓝牙。请到系统设置里手动授权。");
            }
        }
    }

    @SuppressLint("MissingPermission")
    private static String safeName(BluetoothDevice device) {
        try {
            String name = device.getName();
            if (name != null && !name.isEmpty()) {
                return name;
            }
        } catch (SecurityException ignored) {
        }
        return "未知设备";
    }

    private static String safeAddress(BluetoothDevice device) {
        try {
            return device.getAddress();
        } catch (SecurityException e) {
            return "";
        }
    }
}
