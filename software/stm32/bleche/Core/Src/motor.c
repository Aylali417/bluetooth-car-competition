#include "motor.h"
#include "main.h"

extern TIM_HandleTypeDef htim3;

/* 某个轮子转向相反时，把对应的宏改成 1 即可，不用拆线重接 */
#define INVERT_LF   1
#define INVERT_LR   1
#define INVERT_RF   0
#define INVERT_RR   1

typedef struct
{
    GPIO_TypeDef *port;     /* 方向脚所在端口 */
    uint16_t      in1;      /* 方向脚 1 */
    uint16_t      in2;      /* 方向脚 2 */
    uint32_t      channel;  /* PWM 通道（全部属于 TIM3） */
    uint8_t       invert;   /* 1 = 该电机方向取反 */
} MotorCfg;

/* 数组顺序固定为逻辑轮位：左前、左后、右前、右后。
   物理通道按实际接线：1A=左前，2B=左后，1B=右前，2A=右后。 */
static const MotorCfg motor_cfg[4] =
{
    { GPIOA, AIN1_1_Pin, AIN2_1_Pin, TIM_CHANNEL_1, INVERT_LF },   /* 1 号 A：左前 */
    { GPIOB, BIN1_2_Pin, BIN2_2_Pin, TIM_CHANNEL_4, INVERT_LR },   /* 2 号 B：左后 */
    { GPIOA, BIN1_1_Pin, BIN2_1_Pin, TIM_CHANNEL_2, INVERT_RF },   /* 1 号 B：右前 */
    { GPIOA, AIN1_2_Pin, AIN2_2_Pin, TIM_CHANNEL_3, INVERT_RR },   /* 2 号 A：右后 */
};

/* TIM3 周期 = ARR + 1，Motor_Init 时读一次。
   上层永远用 0~1000 标度，改 PWM 频率/分辨率不用动业务代码，
   避免 ARR=99 时 CCR>=100 恒为高电平导致低速档失效的坑。 */
static uint32_t s_period = 1000;
static int16_t s_car_speed = CAR_SPEED;
static int16_t s_arc_slow = CAR_SPEED * CAR_ARC_PERCENT / 100;

void Motor_Init(void)
{
    s_period = __HAL_TIM_GET_AUTORELOAD(&htim3) + 1u;
    Car_Stop();
}

void Car_SetSpeedLevel(uint8_t level)
{
    if (level > 9) level = 9;

    s_car_speed = (int16_t)((uint32_t)level * 1000u / 9u);
    s_arc_slow = (int16_t)((int32_t)s_car_speed * CAR_ARC_PERCENT / 100);
}

void Car_TestSingle(MotorId id)
{
    Car_Stop();
    Motor_Set(id, CAR_TEST_SPEED);
}

void Motor_Set(MotorId id, int16_t speed)
{
    const MotorCfg *m = &motor_cfg[id];
    uint8_t forward;

    if (speed > 1000)  speed = 1000;
    if (speed < -1000) speed = -1000;

    /* 停止：方向脚全低 + 占空比 0，TB6612 进入滑行停止 */
    if (speed == 0)
    {
        HAL_GPIO_WritePin(m->port, m->in1, GPIO_PIN_RESET);
        HAL_GPIO_WritePin(m->port, m->in2, GPIO_PIN_RESET);
        __HAL_TIM_SET_COMPARE(&htim3, m->channel, 0);
        return;
    }

    forward = (speed > 0) ? 1 : 0;
    if (m->invert) forward = !forward;

    if (forward)
    {
        HAL_GPIO_WritePin(m->port, m->in1, GPIO_PIN_SET);
        HAL_GPIO_WritePin(m->port, m->in2, GPIO_PIN_RESET);
    }
    else
    {
        HAL_GPIO_WritePin(m->port, m->in1, GPIO_PIN_RESET);
        HAL_GPIO_WritePin(m->port, m->in2, GPIO_PIN_SET);
    }

    {
        uint32_t duty = (speed > 0) ? (uint32_t)speed : (uint32_t)(-speed);
        uint32_t compare;
        duty = duty * MOTOR_MAX_DUTY / 1000;          /* 0~1000 → 0~MOTOR_MAX_DUTY */
        compare = duty * s_period / 1000u;            /* 再按实际 ARR 归一化到 CCR */
        if (compare > s_period) compare = s_period;
        __HAL_TIM_SET_COMPARE(&htim3, m->channel, compare);
    }
}

void Car_Forward(void)
{
    Motor_Set(MOTOR_LF,  s_car_speed);
    Motor_Set(MOTOR_LR,  s_car_speed);
    Motor_Set(MOTOR_RF,  s_car_speed);
    Motor_Set(MOTOR_RR,  s_car_speed);
}

void Car_Backward(void)
{
    Motor_Set(MOTOR_LF, -s_car_speed);
    Motor_Set(MOTOR_LR, -s_car_speed);
    Motor_Set(MOTOR_RF, -s_car_speed);
    Motor_Set(MOTOR_RR, -s_car_speed);
}

/* 原地左转：左侧后退、右侧前进 */
void Car_TurnLeft(void)
{
    Motor_Set(MOTOR_LF, -s_car_speed);
    Motor_Set(MOTOR_LR, -s_car_speed);
    Motor_Set(MOTOR_RF,  s_car_speed);
    Motor_Set(MOTOR_RR,  s_car_speed);
}

/* 原地右转：左侧前进、右侧后退 */
void Car_TurnRight(void)
{
    Motor_Set(MOTOR_LF,  s_car_speed);
    Motor_Set(MOTOR_LR,  s_car_speed);
    Motor_Set(MOTOR_RF, -s_car_speed);
    Motor_Set(MOTOR_RR, -s_car_speed);
}

void Car_Stop(void)
{
    Motor_Set(MOTOR_LF, 0);
    Motor_Set(MOTOR_LR, 0);
    Motor_Set(MOTOR_RF, 0);
    Motor_Set(MOTOR_RR, 0);
}

/* ---------- 弧线行驶 ----------
   左转 = 右侧比左侧快，右转 = 左侧比右侧快；
   带后退时整体取负，转向方向保持不变。 */

void Car_ForwardLeft(void)
{
    Motor_Set(MOTOR_LF,  s_arc_slow);
    Motor_Set(MOTOR_LR,  s_arc_slow);
    Motor_Set(MOTOR_RF,  s_car_speed);
    Motor_Set(MOTOR_RR,  s_car_speed);
}

void Car_ForwardRight(void)
{
    Motor_Set(MOTOR_LF,  s_car_speed);
    Motor_Set(MOTOR_LR,  s_car_speed);
    Motor_Set(MOTOR_RF,  s_arc_slow);
    Motor_Set(MOTOR_RR,  s_arc_slow);
}

void Car_BackwardLeft(void)
{
    Motor_Set(MOTOR_LF, -s_car_speed);
    Motor_Set(MOTOR_LR, -s_car_speed);
    Motor_Set(MOTOR_RF, -s_arc_slow);
    Motor_Set(MOTOR_RR, -s_arc_slow);
}

void Car_BackwardRight(void)
{
    Motor_Set(MOTOR_LF, -s_arc_slow);
    Motor_Set(MOTOR_LR, -s_arc_slow);
    Motor_Set(MOTOR_RF, -s_car_speed);
    Motor_Set(MOTOR_RR, -s_car_speed);
}
