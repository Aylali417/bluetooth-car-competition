#ifndef MOTOR_H
#define MOTOR_H

#include "stm32f1xx_hal.h"

/* 电机编号：按车头方向看的位置
   LF = 左前，LR = 左后，RF = 右前，RR = 右后 */
typedef enum
{
    MOTOR_LF = 0,   /* 1 号驱动 A 通道 */
    MOTOR_LR,       /* 2 号驱动 B 通道 */
    MOTOR_RF,       /* 1 号驱动 B 通道 */
    MOTOR_RR        /* 2 号驱动 A 通道 */
} MotorId;

/* 电池满电 8.4V，电机是 6V 规格，限制最大占空比避免长时间过压
   1000 对应 100%，800 约等于 80%，满电时平均电压约 6.7V */
#define MOTOR_MAX_DUTY   800

/* 默认对应 App 的 V9；V0~V9 会换算成 0~1000 的速度标度 */
#define CAR_SPEED          1000

/* 弧线内侧轮速度 = 当前档位速度 × 25%，外侧轮保持当前档位速度 */
#define CAR_ARC_PERCENT    25

/* 单电机调试速度：要足够高让 TT 电机能启动（太低会只嗡不转），
   800 ≈ 56% 占空比，架空时足够转动又不算快 */
#define CAR_TEST_SPEED     800

void Motor_Init(void);

/* App 速度档位 0~9，默认 9；修改后立即影响后续运动输出 */
void Car_SetSpeedLevel(uint8_t level);

/* speed: 正数前进、负数后退、0 停止，范围 -1000 ~ 1000 */
void Motor_Set(MotorId id, int16_t speed);

/* 单电机调试：其余三轮全停，指定轮子正转，用来定位电机编号 */
void Car_TestSingle(MotorId id);

void Car_Forward(void);
void Car_Backward(void);
void Car_TurnLeft(void);
void Car_TurnRight(void);
void Car_Stop(void);

/* 弧线行驶：边走边转，不原地打转 */
void Car_ForwardLeft(void);    /* 前进 + 左转 */
void Car_ForwardRight(void);   /* 前进 + 右转 */
void Car_BackwardLeft(void);   /* 后退 + 左转 */
void Car_BackwardRight(void);  /* 后退 + 右转 */

#endif
