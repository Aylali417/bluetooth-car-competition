package com.example.btcar;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 控制台（横屏）。
 *
 * 操作模型：
 * - 按住方向键 → 发对应指令，松开 → 立刻发 S（停）；
 * - 同时按住“前进 + 左转”会自动组合成弧线指令 Q（右前轮全速、左前轮减速），
 *   这比先前进再原地转要快得多，是单圈竞速的关键操作；
 * - 只要还有方向键被按住，App 每 200ms 重发一次当前指令（心跳）。
 *   STM32 端有 600ms 通信超时保护：手机死机、掉电、走出蓝牙范围时车一定停。
 */
public class ControlActivity extends AppCompatActivity {

    private static final int MASK_FORWARD = 1;
    private static final int MASK_BACK = 2;
    private static final int MASK_LEFT = 4;
    private static final int MASK_RIGHT = 8;

    private static final long HEARTBEAT_MS = 200;

    private int mask = 0;
    private int speedLevel = 9;
    private String currentCommand = "S";
    private boolean linkLost = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            if (!"S".equals(currentCommand)) {
                BtLink.get().send(currentCommand);
                handler.postDelayed(this, HEARTBEAT_MS);
            }
        }
    };

    private final BtLink.LinkLostListener lostListener = () -> {
        linkLost = true;
        mask = 0;
        currentCommand = "S";
        handler.removeCallbacks(heartbeat);
        updateStatus();
    };

    private TextView tvStatus;
    private TextView tvSpeed;
    private TextView tvCommand;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_control);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        tvStatus = findViewById(R.id.tvStatus);
        tvSpeed = findViewById(R.id.tvSpeed);
        tvCommand = findViewById(R.id.tvCommand);

        bindHoldKey(findViewById(R.id.btnUp), MASK_FORWARD);
        bindHoldKey(findViewById(R.id.btnDown), MASK_BACK);
        bindHoldKey(findViewById(R.id.btnLeft), MASK_LEFT);
        bindHoldKey(findViewById(R.id.btnRight), MASK_RIGHT);

        View.OnClickListener stop = v -> {
            mask = 0;
            applyCommand("S");
        };
        findViewById(R.id.btnStop).setOnClickListener(stop);
        findViewById(R.id.btnStopBig).setOnClickListener(stop);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        SeekBar seekSpeed = findViewById(R.id.seekSpeed);
        seekSpeed.setProgress(speedLevel);
        seekSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedLevel = progress;
                tvSpeed.setText("速度 " + Math.round(progress * 100f / 9f) + "%");
                if (fromUser) {
                    BtLink.get().send("V" + progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        tvSpeed.setText("速度 " + Math.round(speedLevel * 100f / 9f) + "%");

        updateStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        BtLink.get().setLinkLostListener(lostListener);
        if (!BtLink.get().isConnected()) {
            Toast.makeText(this, "蓝牙未连接，请返回重新连接", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        updateStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 退到后台 / 锁屏 / 来电：先确保车停下
        mask = 0;
        applyCommand("S");
        BtLink.get().setLinkLostListener(null);
    }

    @Override
    public void onBackPressed() {
        mask = 0;
        applyCommand("S");
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    // ------------------------------------------------------------------

    /**
     * 把某个按键绑定成“按住生效”。用 OnTouchListener 而不是 OnClickListener，
     * 因为只有 touch 事件能可靠拿到按下/抬起的时刻，这对小车是安全底线。
     */
    private void bindHoldKey(View view, final int dirBit) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mask |= dirBit;
                    v.setPressed(true);
                    v.setAlpha(0.72f);
                    refreshCommand();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mask &= ~dirBit;
                    v.setPressed(false);
                    v.setAlpha(1f);
                    refreshCommand();
                    return true;
                default:
                    return true;
            }
        });
    }

    /** 根据“当前按住了哪些键”组合出唯一一条协议指令。 */
    private void refreshCommand() {
        boolean forward = (mask & MASK_FORWARD) != 0;
        boolean back = (mask & MASK_BACK) != 0;
        boolean left = (mask & MASK_LEFT) != 0;
        boolean right = (mask & MASK_RIGHT) != 0;

        String command;
        if (forward && left) {
            command = "Q";      // 前进 + 左转（弧线）
        } else if (forward && right) {
            command = "E";      // 前进 + 右转（弧线）
        } else if (back && left) {
            command = "Z";      // 后退 + 左转
        } else if (back && right) {
            command = "C";      // 后退 + 右转
        } else if (forward) {
            command = "F";
        } else if (back) {
            command = "B";
        } else if (left) {
            command = "L";
        } else if (right) {
            command = "R";
        } else {
            command = "S";
        }
        applyCommand(command);
    }

    private void applyCommand(String command) {
        currentCommand = command;
        BtLink.get().send(command);

        handler.removeCallbacks(heartbeat);
        if (!"S".equals(command)) {
            handler.postDelayed(heartbeat, HEARTBEAT_MS);
        }
        tvCommand.setText(describe(command));
    }

    private void updateStatus() {
        if (linkLost || !BtLink.get().isConnected()) {
            tvStatus.setText("⚠ 连接已断开，已发停车");
            tvStatus.setTextColor(getColor(R.color.danger));
        } else {
            tvStatus.setText("● 已连接 " + BtLink.get().getDeviceName());
            tvStatus.setTextColor(getColor(R.color.ok));
        }
    }

    private static String describe(String command) {
        switch (command) {
            case "F":
                return "前进";
            case "B":
                return "后退";
            case "L":
                return "左转";
            case "R":
                return "右转";
            case "Q":
                return "前进 + 左转";
            case "E":
                return "前进 + 右转";
            case "Z":
                return "后退 + 左转";
            case "C":
                return "后退 + 右转";
            default:
                return "停止";
        }
    }
}
