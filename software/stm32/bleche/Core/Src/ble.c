#include "ble.h"
#include "protocol.h"

extern UART_HandleTypeDef huart1;
static uint8_t ble_ch;     /* 接收缓冲，HAL 只往这里写 */
static uint8_t echo_ch;    /* 回显缓冲，非阻塞发送时必须常驻 */

void BLE_Init(void)
{
    HAL_UART_Receive_IT(&huart1, &ble_ch, 1);
}

/* 接收完成回调：必须先重新挂接收，再回显、派发 */
void HAL_UART_RxCpltCallback(UART_HandleTypeDef *huart)
{
    if(huart == &huart1)
    {
        uint8_t ch = ble_ch;

        /* 立刻恢复接收，避免回显期间来的字节造成溢出丢数据 */
        HAL_UART_Receive_IT(&huart1, &ble_ch, 1);

        /* 回显用非阻塞方式，调试用 */
        echo_ch = ch;
        HAL_UART_Transmit_IT(&huart1, &echo_ch, 1);

        Protocol_Dispatch(ch);
    }
}

/* 溢出/噪声等错误后必须恢复接收，否则一次 ORE 会让串口永久收不到数据 */
void HAL_UART_ErrorCallback(UART_HandleTypeDef *huart)
{
    if(huart == &huart1)
    {
        __HAL_UART_CLEAR_OREFLAG(huart);
        HAL_UART_Receive_IT(&huart1, &ble_ch, 1);
    }
}
