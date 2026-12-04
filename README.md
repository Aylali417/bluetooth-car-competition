# 蓝牙遥控四驱小车 · 工程总览

> 面向「26 秋蓝牙小车」的一套完整实现：手机 App 通过 HC-05 经典蓝牙 SPP 发单字符指令，
> STM32F103C8T6 解析后驱动 **两片 TB6612FNG** 控制 **四个 TT 减速电机**，实现前进、后退、
> 原地转向、弧线转弯与 V0~V9 调速。本 README 是**整个工程的总说明**，覆盖硬件、固件、App 与结构；
> 成员分工见 [第 10 节](#10-成员贡献与文档索引)，硬件与 App 的明细分别见
> [`README/README硬件.md`](../README/README硬件.md) 与
> [`README/蓝牙小车后端.md`](../README/蓝牙小车后端.md)。

```
┌──────────────┐  蓝牙 SPP   ┌────────┐  UART 9600   ┌────────────────┐  PWM 4ch  ┌──────────────┐
│ Android App  │ ──────────► │ HC-05  │ ───────────► │ STM32F103C8T6  │ ────────► │ TB6612FNG×2 │ ──► TT 电机 ×4
│  (software)  │  2.4GHz     │ (从机) │  PA9 / PA10  │  TIM3 CH1~CH4  │           │              │
└──────────────┘             └────────┘              └────────────────┘           └──────────────┘
```

---

## 1. 目录结构

```
ble_car/
├── README.md                      # ← 本文件：工程总说明
├── hardware/                      # 硬件（原理图 / PCB / 接线）
│   ├── drawing/
│   │   └── 外设接线逻辑.docx      # 外设接线逻辑说明
│   └── schematic/
│       ├── 原理图_小车_合并版.png  # 原理图整页
│       ├── PCB_顶层.png           # PCB 顶层布局 / 覆铜
│       └── PCB_底层.png           # PCB 底层布局 / 覆铜
├── software/                      # 软件（App + 固件）
│   ├── app/                       # Android 控制端（Java）
│   │   ├── src/main/java/com/example/btcar/
│   │   │   ├── MainActivity.java  # 连接页：列出已配对设备并建立 SPP 连接
│   │   │   ├── ControlActivity.java # 控制台：方向键、速度档、心跳、断线停车
│   │   │   └── BtLink.java        # 蓝牙 SPP 连接管理（单例）
│   │   ├── src/main/res/          # 布局、图标、字符串、主题
│   │   ├── src/main/AndroidManifest.xml
│   │   └── build.gradle           # App 模块级构建配置
│   └── stm32/
│       └── bleche/                # STM32CubeIDE 工程（HAL 库）
│           ├── bleche.ioc         # CubeMX 配置
│           └── Core/
│               ├── Inc/
│               │   ├── main.h     # 方向引脚定义（改硬件只改这里）
│               │   ├── motor.h    # 电机 / 小车控制接口与参数宏
│               │   ├── protocol.h # 指令派发接口
│               │   ├── ble.h      # 蓝牙接收接口
│               │   ├── tim.h  usart.h  gpio.h  # CubeMX 生成
│               └── Src/
│                   ├── main.c     # 初始化 + 主循环（含可选上电自检）
│                   ├── motor.c    # TB6612 驱动、速度档、弧线差速
│                   ├── protocol.c # 单字符指令 → 动作映射
│                   ├── ble.c      # USART1 中断接收 + 回显 + 派发
│                   └── tim.c usart.c gpio.c  # CubeMX 生成
└── structure/                     # 机械结构
    ├── 3d_model/                  # 车身 STL 模型（蓝牙小车 1.1 / 1.2 / 2.1 / 2.2）
    └── drawing/
        └── 结构，蓝牙小车(2).docx  # 结构设计说明
```

---

## 2. 系统组成与数据流

1. **App 端**：`MainActivity` 列出系统已配对的蓝牙设备，用户选中后由 `BtLink` 建立 RFCOMM/SPP 连接；
   进入 `ControlActivity` 后，按住方向键即向串口写入一个 ASCII 字符。
2. **链路**：HC-05 以经典蓝牙 SPP 从机模式工作，把收到的字节透传到 UART。
3. **固件端**：`ble.c` 用 `HAL_UART_Receive_IT` 逐字节中断接收，收到一个字节就重新挂接收、回显、
   再交给 `protocol.c` 派发；`protocol.c` 把字符翻译成 `motor.c` 的动作函数。
4. **执行**：`motor.c` 通过 TIM3 四路 PWM + 8 个方向 GPIO 驱动两片 TB6612，控制四个轮子的转速与方向。

> 说明：组员文档 `蓝牙小车后端.md` 描述的是早期**两轮**固件（含 600ms 通信超时看门狗）；
> 本仓库 `bleche` 为当前**四驱**固件，安全停车由 **App 侧**保证（松开按键 / 退后台 / 断线即发 `S`），
> 固件端未实现超时看门狗，以下内容均以 `bleche` 实际代码为准。

---

## 3. 通信协议

App 每按一次键只发 **1 个 ASCII 字符**（调速为 `V` + 1 位数字），STM32 收到即执行。
SPP 是可靠传输（蓝牙底层自带重传），单字符延迟最低。运动指令大小写均可。

| 指令 | 含义 | 四轮动作（左前 / 左后 / 右前 / 右后） |
|:---:|---|---|
| `F` | 前进 | +V / +V / +V / +V |
| `B` | 后退 | −V / −V / −V / −V |
| `L` | 原地左转 | −V / −V / +V / +V |
| `R` | 原地右转 | +V / +V / −V / −V |
| `Q` | 前进 + 左转（弧线） | +25%V / +25%V / +V / +V |
| `E` | 前进 + 右转（弧线） | +V / +V / +25%V / +25%V |
| `Z` | 后退 + 左转 | −V / −V / −25%V / −25%V |
| `C` | 后退 + 右转 | −25%V / −25%V / −V / −V |
| `S` | 停止 | 0 / 0 / 0 / 0 |
| `V0`~`V9` | 速度档 | V0=0% … V9=100%，默认 V9；调速后立即刷新当前动作 |
| `1`~`4` | 单电机调试 | 1=左前、2=左后、3=右前、4=右后，其余轮停止（定位轮位用） |

弧线内侧轮速度 = 当前档位速度 × 25%（`CAR_ARC_PERCENT`），外侧轮保持当前档位速度，
这样边走边转，比先停再原地转更快，是单圈竞速的关键操作。

---

## 4. 硬件设计

> 硬件部分由刘佳丽完成，详细分工与缺陷修复见 [`README/README硬件.md`](../README/README硬件.md)。

### 4.1 核心器件

- 主控：STM32F103C8T6（HSE 8 MHz → PLL ×9 → SYSCLK 72 MHz）
- 电机驱动：TB6612FNG × 2，驱动 4 个 TT 减速电机
- 蓝牙：HC-05（经典蓝牙 SPP 从机，9600 8N1）
- 电源：7.4 V 锂电池 → TB6612 `VM`（电机）；MP1584 降压到 5 V → AMS1117 → 3.3 V（逻辑）

### 4.2 引脚分配（以 `main.h` / `tim.c` 实际代码为准）

**PWM（TIM3，1 kHz，PSC=71，ARR=999）**

| 通道 | 引脚 | 驱动 | 电机 |
|---|---|---|---|
| TIM3_CH1 | PA6 | 1 号 PWMA | 左前 |
| TIM3_CH2 | PA7 | 1 号 PWMB | 右前 |
| TIM3_CH3 | PB0 | 2 号 PWMA | 右后 |
| TIM3_CH4 | PB1 | 2 号 PWMB | 左后 |

**方向脚（推挽输出）**

| 电机 | 驱动 / 通道 | IN1 | IN2 |
|---|---|---|---|
| 左前 | 1 号 A | PA0 | PA1 |
| 右前 | 1 号 B | PA2 | PA3 |
| 右后 | 2 号 A | PA4 | PA5 |
| 左后 | 2 号 B | PB12 | PB13 |

**其它**

| 功能 | 引脚 / 说明 |
|---|---|
| HC-05 TXD → STM32 | PA10（USART1_RX），交叉连接 |
| HC-05 RXD ← STM32 | PA9（USART1_TX），9600 8N1 |
| TB6612 STBY | 两片硬件直接接 3.3 V 拉高，不占 GPIO |
| ST-Link 下载 | PA13(SWDIO)、PA14(SWCLK)、NRST、GND，**不引板载 3.3 V**，目标板独立供电 |

> 电机方向若与预期相反，改 `motor.c` 顶部 `INVERT_LF / INVERT_LR / INVERT_RF / INVERT_RR`
> （当前为 `1 / 1 / 0 / 1`）即可，无需拆线。

### 4.3 电气要点（来自硬件文档）

- 全板统一为一张 `GND`、一张 `+5V`、一张 `VCC`(3.3V)，强电 `VM` 与弱电分离；
- `VM` 与 GND 之间并大电解电容，防止电机启动瞬间电压跌落导致 MCU 复位；
- 电池入口有 SS34 防反接；USB 与降压输出的 5V 共网，**不建议 USB 与电池同时接入**。

---

## 5. 固件说明（`software/stm32/bleche`）

基于 STM32CubeMX 生成的 **HAL 库**工程，业务代码全部写在 `USER CODE` 区域内。

### 5.1 关键参数（`motor.h`）

| 宏 | 值 | 含义 |
|---|---|---|
| `MOTOR_MAX_DUTY` | 800 | 最大占空比上限（≈80%），避免 6V 电机长时间过压 |
| `CAR_SPEED` | 1000 | 默认速度标度（对应 App V9） |
| `CAR_ARC_PERCENT` | 25 | 弧线内侧轮速度 = 档位速度 × 25% |
| `CAR_TEST_SPEED` | 800 | 单电机调试速度（≈56%，够 TT 电机启动） |

上层永远用 `−1000 ~ +1000` 标度，`Motor_Set` 内部按实际 ARR 归一化到 CCR，
改 PWM 频率/分辨率不需要动业务代码。

### 5.2 主流程（`main.c`）

```
HAL_Init → SystemClock_Config(72MHz) → MX_GPIO / MX_TIM3 / MX_USART1
→ 启动 TIM3 四路 PWM → Motor_Init → BLE_Init（挂 UART 接收中断）
→ while(1) 空闲（MOTOR_BOOT_TEST=0 时等待蓝牙指令）
```

`MOTOR_BOOT_TEST` 置 1 时上电自动逐通道自检（每轮正转 2s 停 0.5s 循环），用于定位轮位；
**自检时车轮必须架空**。

### 5.3 指令解析（`protocol.c`）

- `V` 只是前缀，下一个数字才是档位；`V` 后接非数字时仍按普通指令处理；
- 方向指令会记录为当前方向，调速后自动重放该方向，实现“调速立即生效且不中断当前运动”；
- 单电机调试指令（1~4）不记录方向，避免之后调速时意外恢复运动；
- 未知字节（含 App 附加的 `\r \n`）直接忽略。

### 5.4 串口健壮性（`ble.c`）

- 接收完成回调里**先重新挂接收**，再回显、派发，避免回显期间丢字节；
- `HAL_UART_ErrorCallback` 清除 ORE 标志并恢复接收，防止一次溢出导致串口永久收不到数据；
- 回显用非阻塞发送，缓冲字节常驻。

### 5.5 烧录

- 用 STM32CubeIDE 打开 `software/stm32/bleche`，Run/Debug 自动下载；
- 或用 STM32CubeProgrammer 烧录 `.elf/.hex/.bin`；
- BOOT0 = 0、BOOT1 = 0；ST-Link 仅接 SWDIO / SWCLK / GND，**目标板用电池独立供电**，不要用 ST-Link 的 3.3V 给目标板供电。

---

## 6. Android App（`software/app`）

- **包名**：`com.example.btcar`，`minSdk 24`、`targetSdk 34`，Java 17，依赖 AppCompat 与 Material；
- `MainActivity`：列出系统**已配对**设备（不主动扫描，避开定位权限与各家 ROM 扫描限制），点选建立 SPP 连接；
- `ControlActivity`（固定横屏）：
  - 按住方向键发指令，**松开立刻发 `S`**（用 `OnTouchListener` 精确拿到按下/抬起时刻）；
  - 同时按住“前进+左/右转”自动组合成弧线指令 `Q/E`，后退同理 `Z/C`；
  - 只要还有方向键按住，每 **200 ms 重发一次**当前指令（心跳），防止链路抖动丢包后车停住；
  - 速度 SeekBar 发送 `V0~V9`，立即生效；
  - `FLAG_KEEP_SCREEN_ON` 防止比赛中自动锁屏；
  - `onPause` / 退后台 / 断线监听都会先发 `S` 停车，是失控保护的核心。
- 权限：`BLUETOOTH` / `BLUETOOTH_ADMIN`（≤Android 11，安装即生效），
  `BLUETOOTH_CONNECT`（Android 12+，需运行时授予“附近的设备”权限）。

### 6.1 构建与安装

1. 用 Android Studio 打开 `software/app`（或包含根 Gradle 配置的完整工程目录），等待 Gradle 同步；
2. 点 ▶ 运行到手机，或 *Build → Build APK(s)*；首次同步需联网下载依赖；
3. 安装到手机前先在系统蓝牙里配对 HC-05（PIN 通常 `1234`），再打开 App 连接。

> 命令行编译与换机器注意事项（`local.properties`、SDK 路径等）可参考组员文档
> [`README/蓝牙小车后端.md`](../README/蓝牙小车后端.md) 的“快速开始”章节。

---

## 7. 机械结构（`structure`）

- `3d_model/`：四版车身 STL 模型（`蓝牙小车1.1 / 1.2 / 2.1 / 2.2.STL`），用于 3D 打印底盘；
- `drawing/结构，蓝牙小车(2).docx`：结构设计说明；
- 设计目标：把电池、驱动板、主控都压在底盘投影内，满足比赛尺寸限制，同时给驱动轮上方配重以增加抓地力。

---

## 8. 快速上手（三步）

1. **装 App**：编译安装到安卓手机，系统蓝牙配对 HC-05（PIN `1234`），打开 App 连接；
2. **烧固件**：STM32CubeIDE 打开 `software/stm32/bleche`，用 ST-Link 下载到小车（目标板电池独立供电）；
3. **通电测试**：先把车架空测方向，再落地；方向反了改 `motor.c` 的 `INVERT_*`，速度用 V 档调。

---

## 9. 常见问题排查

| 现象 | 最可能原因 | 处理 |
|---|---|---|
| App 设备列表为空 | 未在系统蓝牙配对 / 蓝牙未开 / 权限被拒 | 先配对；授予“附近的设备”权限；点刷新 |
| 连接失败 | HC-05 被另一台手机占用 / 模块未上电 | 断开其它连接；给小车重新上电 |
| 连上但车不动 | STBY 未拉高 / VM 没电 / 未共地 / PWM 无输出 | 量 STBY=3.3V、VM≈7.4V；量 PA6/PB0 对地电压随档位变化 |
| 只有部分轮子转 | 对应路方向脚或 PWM 接错 | 发 `1`~`4` 单电机调试定位是哪一路 |
| 前进变后退 | 该电机线极性反了 | 改 `motor.c` 对应 `INVERT_*`，或对调电机两根线 |
| 跑着突然停 | App 退后台 / 锁屏 / 断线触发了停车 | 比赛时关闭省电模式、保持 App 前台 |
| 完全无响应、串口无数据 | 波特率不是 9600 | HC-05 默认 9600；用 AT 命令 `AT+UART?` 核对 |

**上电顺序**：先开小车电源 → 等 HC-05 慢闪 → 再开 App 连接 → 最后放车上赛道。

---

## 10. 成员贡献与文档索引

### 10.1 成员分工

| 成员 | 负责模块 | 完成的工作 | 对应文件 |
|---|---|---|---|
| 刘佳丽 | hardware | 原理图与外设接线、最小系统与小车外围两工程合并、全板网络统一与缺陷修复、PCB 板框 / 布局 / 布线 / 覆铜 | [`hardware/schematic/`](hardware/schematic)、[`hardware/drawing/外设接线逻辑.docx`](hardware/drawing/外设接线逻辑.docx)、[`README/README硬件.md`](../README/README硬件.md) |
| 张艺嘉 | structure | 车身 3D 建模与 3D 打印底盘（四版模型迭代）、结构设计说明文档 | [`structure/3d_model/`](structure/3d_model)、[`structure/drawing/结构，蓝牙小车(2).docx`](structure/drawing/结构，蓝牙小车(2).docx) |
| 李若熙 | stm32 | STM32CubeIDE 工程搭建、TIM3 四路 PWM + 8 路方向 GPIO 驱动、单字符蓝牙指令解析与协议派发、V0~V9 调速与弧线差速、串口中断接收健壮性（ORE 恢复）、上电逐通道自检 | [`software/stm32/bleche/`](software/stm32/bleche) |
| 曹乐薰 | app | Android 控制端开发：已配对设备连接页、横屏控制台、按住生效方向键、200ms 心跳、V0~V9 调速滑条、退后台 / 断线自动停车 | [`software/app/`](software/app)、[`README/蓝牙小车后端.md`](../README/蓝牙小车后端.md) |

### 10.2 文档索引

| 文档 | 内容 | 负责人 |
|---|---|---|
| 本文件 `README.md` | 工程总览：硬件 + 固件 + App + 结构 | 汇总 |
| [`README/README硬件.md`](../README/README硬件.md) | 原理图、PCB 画板、网络统一与缺陷修复 | 刘佳丽 |
| [`README/蓝牙小车后端.md`](../README/蓝牙小车后端.md) | App + 固件（早期两轮版本）的设计与编译说明 | 曹乐薰 |
| [`hardware/drawing/外设接线逻辑.docx`](hardware/drawing/外设接线逻辑.docx) | 外设接线逻辑 | 刘佳丽 |
| [`structure/drawing/结构，蓝牙小车(2).docx`](structure/drawing/结构，蓝牙小车(2).docx) | 机械结构设计 | 张艺嘉 |
