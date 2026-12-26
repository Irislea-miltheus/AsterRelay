# 鱼鹰 YDP302B002-V6 首次点亮

适用板为 YD-ESP32-S3 2022-V1.3 N16R8、AXS15231E、鱼鹰原装 V1.1 测试板。程序仅测试显示，无触摸、BLE 或指令库逻辑。已编译，未上板。若到货标签是 B001、AXS15231B、其他转接板或没有丝印，先停下核对版本和方向。

[打印 A4 接线图](wiring.pdf) · [高清接线图](wiring.png)

## 先刷程序，再接屏幕

1. 拔 USB，断开电池和旧屏全部接线。只用开发板的 COM 口连电脑，关闭串口监视器。下列命令从项目根目录运行。先列端口，COM7 是上次使用的端口。
2. 仅适用于本项目已知从 app0 启动的原型板。首次操作应另存完整 Flash。脚本只备份 0x10000 起的 0x640000 字节 app0，不能恢复其他分区，不检查当前 OTA 槽。不要用于其他布局或启用闪存加密的设备。

~~~powershell
Set-Location firmware/osptek_diag
$py = "$HOME/.platformio/penv/Scripts/python.exe"
& $py -m platformio device list
& $py -m platformio run
~~~

确认编译成功、端口和板型正确后才运行下一条。脚本比对板上分区表，备份 app0 到 backups，写入测试应用并回读验证。保存本次输出的备份文件名。不会主动擦除 NVS、改写引导或分区表。遇到错误停止，不要整片擦除。

~~~powershell
& $py flash.py COM7 --write-app0
~~~

3. 拔 USB 后再接排线和跳线。核对 FPC 金手指朝向与插座触点、锁扣、IM3 选高（图示 R7 装、R8 空）。按图接 11 根短线，J1-3、J1-8、J2-2 至 J2-4 暂空。J2-1 让触摸复位保持高，J2-5 只接背光控制。转接板供电 J2-8 接 3V3，J2-7 接 GND。不要把裸屏直接连开发板。不要同时接电池或附加电源。
4. 复查后插 COM 口 USB，松开 BOOT。观察每色 1.5 秒的红、绿、蓝、白、黑，随后约 4.5 秒色条和灰阶，最后网格上白条循环向右。检查四边白框、左上黄三角、右下品红方块。可打开串口后按 r 重播。

~~~powershell
& $py -m platformio device monitor -p COM7 -b 115200
~~~

| 串口字符 | 操作 |
|---|---|
| r | 复位屏幕并重播，保留当前背光值 |
| 0 至 4 | 定格红、绿、蓝、白、黑 |
| 5 或 6 | 定格色条或播放移动条 |
| b、+、- | 关背光、调亮、调暗。默认 48/255，上限 128/255。关灯后按 + 恢复 |

## 排查和还原

- 串口 TX 只代表主控已提交传输，没有读取屏幕 ID 或像素。黑屏先排除 4 或 b，按 + 和 3。若仍无显示，断电检查电源、背光、FPC、复位和片选。异常发热立即断电。
- 有背光但无图先查 IM3、SCL 和 D0。花屏查 D0 至 D3 顺序和线长。红蓝对调记录色序，不要互换数据线。仅刷新有撕裂时记录现象，本程序没有等待 TE。
- 退出串口，拔 USB、拆新屏，仅接 COM，再用下面命令选择首次备份。恢复后拔 USB，按原型接线接回 MSP2807。备份校验和分区拦截已模拟测试，真实刷写待验证。

~~~powershell
Get-ChildItem backups
& $py flash.py COM7 --write-app0 --restore .\backups\首次备份文件名.bin
~~~

## 驱动依据

[鱼鹰 E 版示例](https://github.com/osptek/display-tft-3.02inch-170x560/tree/70ce40288fbf404332f81629d1188b416737b751/examples/esp32s3-3.02-tft-170x560-spi-axs15231e-bringup/main) 的 board_config.h 选择 QSPI 和 ROTATE90，board_lcd.c 使用单线 02 00 寄存器 00 或 32 00 写入命令 00。程序直接调用 SPI2 半双工 DMA，模式 0，从厂商 40 MHz 降为 10 MHz。硬件横屏 560×170，每次设置 10 行窗口，首块用 2C，后续用 3C，RGB565 高字节先发，四线传像素。每块 11200 字节，无需全帧缓存。

src/init.h 来自 OSPTEK 鱼鹰光电 © 2026 的 lcd_init_xy.inc，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。将 29 条记录改为定长数组，保留参数及等待时间。引脚依据[转接板 V1.1 原理图](https://github.com/osptek/display-tft-3.02inch-170x560/tree/70ce40288fbf404332f81629d1188b416737b751/versions/YDP302B002-V6/adapter)重新绘制，虚实线表示本次测试选择。
