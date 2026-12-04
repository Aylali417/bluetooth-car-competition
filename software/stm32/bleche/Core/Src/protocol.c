#include "protocol.h"

/* ===================== 蓝牙指令表 =====================
   运动指令（大小写都接受，手机 App 输入大写最方便）
     F 前进            B 后退              S 停止
     L 原地左转        R 原地右转
     Q 前进 + 左转     E 前进 + 右转       （弧线）
     Z 后退 + 左转     C 后退 + 右转       （弧线）

   App 速度滑条：V0~V9，默认 V9；调速后立即刷新当前动作。
   单电机调试：1 左前、2 左后、3 右前、4 右后，S 停止。
====================================================== */

static uint8_t s_expect_speed;
static char s_direction = 'S';

static void apply_direction(void)
{
    switch (s_direction)
    {
        case 'F': Car_Forward();       break;
        case 'B': Car_Backward();      break;
        case 'L': Car_TurnLeft();      break;
        case 'R': Car_TurnRight();     break;
        case 'Q': Car_ForwardLeft();   break;
        case 'E': Car_ForwardRight();  break;
        case 'Z': Car_BackwardLeft();  break;
        case 'C': Car_BackwardRight(); break;
        default:  Car_Stop();          break;
    }
}

void Protocol_Dispatch(uint8_t cmd)
{
    /* V 只是前缀，下一个数字才是档位；V 后接 S 等非数字时仍按普通指令处理 */
    if (s_expect_speed)
    {
        s_expect_speed = 0;
        if (cmd >= '0' && cmd <= '9')
        {
            Car_SetSpeedLevel((uint8_t)(cmd - '0'));
            apply_direction();
            return;
        }
    }

    if (cmd == 'V' || cmd == 'v')
    {
        s_expect_speed = 1;
        return;
    }

    switch (cmd)
    {
        case 'F': case 'f': s_direction = 'F'; apply_direction(); break;
        case 'B': case 'b': s_direction = 'B'; apply_direction(); break;
        case 'L': case 'l': s_direction = 'L'; apply_direction(); break;
        case 'R': case 'r': s_direction = 'R'; apply_direction(); break;
        case 'Q': case 'q': s_direction = 'Q'; apply_direction(); break;
        case 'E': case 'e': s_direction = 'E'; apply_direction(); break;
        case 'Z': case 'z': s_direction = 'Z'; apply_direction(); break;
        case 'C': case 'c': s_direction = 'C'; apply_direction(); break;
        case 'S': case 's': s_direction = 'S'; apply_direction(); break;

        /* 单电机调试不记录为行驶方向，避免之后调速时意外恢复运动 */
        case '1': s_direction = 'S'; Car_TestSingle(MOTOR_LF); break;
        case '2': s_direction = 'S'; Car_TestSingle(MOTOR_LR); break;
        case '3': s_direction = 'S'; Car_TestSingle(MOTOR_RF); break;
        case '4': s_direction = 'S'; Car_TestSingle(MOTOR_RR); break;

        default:
            /* 未知指令（含 App 自动附加的 \r \n）直接忽略 */
            break;
    }
}
