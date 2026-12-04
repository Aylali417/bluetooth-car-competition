/* USER CODE BEGIN Header */
/**
  ******************************************************************************
  * @file           : main.h
  * @brief          : Header for main.c file.
  *                   This file contains the common defines of the application.
  ******************************************************************************
  * @attention
  *
  * Copyright (c) 2026 STMicroelectronics.
  * All rights reserved.
  *
  * This software is licensed under terms that can be found in the LICENSE file
  * in the root directory of this software component.
  * If no LICENSE file comes with this software, it is provided AS-IS.
  *
  ******************************************************************************
  */
/* USER CODE END Header */

/* Define to prevent recursive inclusion -------------------------------------*/
#ifndef __MAIN_H
#define __MAIN_H

#ifdef __cplusplus
extern "C" {
#endif

/* Includes ------------------------------------------------------------------*/
#include "stm32f1xx_hal.h"

/* Private includes ----------------------------------------------------------*/
/* USER CODE BEGIN Includes */

/* USER CODE END Includes */

/* Exported types ------------------------------------------------------------*/
/* USER CODE BEGIN ET */

/* USER CODE END ET */

/* Exported constants --------------------------------------------------------*/
/* USER CODE BEGIN EC */

/* USER CODE END EC */

/* Exported macro ------------------------------------------------------------*/
/* USER CODE BEGIN EM */

/* USER CODE END EM */

/* Exported functions prototypes ---------------------------------------------*/
void Error_Handler(void);

/* USER CODE BEGIN EFP */

/* USER CODE END EFP */

/* Private defines -----------------------------------------------------------*/
/* 方向脚按《蓝牙遥控四驱小车_接线总表》定义，两块 TB6612 的 STBY 硬件直接接 3.3V，
   因此不占用 GPIO。PWM 四路见 tim.c（TIM3_CH1~CH4）。 */

/* 1 号 TB6612：A 通道 = 左前，B 通道 = 右前 */
#define AIN1_1_Pin GPIO_PIN_0
#define AIN1_1_GPIO_Port GPIOA
#define AIN2_1_Pin GPIO_PIN_1
#define AIN2_1_GPIO_Port GPIOA
#define BIN1_1_Pin GPIO_PIN_2
#define BIN1_1_GPIO_Port GPIOA
#define BIN2_1_Pin GPIO_PIN_3
#define BIN2_1_GPIO_Port GPIOA

/* 2 号 TB6612：A 通道 = 右后，B 通道 = 左后 */
#define AIN1_2_Pin GPIO_PIN_4
#define AIN1_2_GPIO_Port GPIOA
#define AIN2_2_Pin GPIO_PIN_5
#define AIN2_2_GPIO_Port GPIOA
#define BIN1_2_Pin GPIO_PIN_12
#define BIN1_2_GPIO_Port GPIOB
#define BIN2_2_Pin GPIO_PIN_13
#define BIN2_2_GPIO_Port GPIOB

/* USER CODE BEGIN Private defines */

/* USER CODE END Private defines */

#ifdef __cplusplus
}
#endif

#endif /* __MAIN_H */
