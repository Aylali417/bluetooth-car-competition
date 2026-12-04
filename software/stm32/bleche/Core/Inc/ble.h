#ifndef BLE_H
#define BLE_H

#include "stm32f1xx_hal.h"

void BLE_Init(void);
void BLE_RxCpltCallback(uint8_t ch);

#endif
