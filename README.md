# 星序寻呼机 · AsterRelay

按一下，八枚青色星符闪烁，四行乱码逐字解开，留下一条中文指令。

这是受《边狱巴士》里恩的指令终端启发的非官方个人硬件项目。可以先在浏览器体验，再用 ESP32-S3 和 SPI 彩屏搭出实体原型。动画时序和交互是本项目的设计。

![指令显示模拟图](docs/images/instruction.png)

上图用固件字库和 Logo 模拟了 320 × 240 验证屏。待机时中央显示亮色标志，接收后改为暗灰水印，青色正文居中显示，四角标记隐藏。新版水印效果尚待实机确认。

## 两种体验

- **电脑**　下载后用浏览器打开 [index.html](index.html)，点击按键或按空格。右上角可静音，指令保存在当前浏览器。页面已内嵌音效，可离线使用。
- **实体**　使用 [v3 固件](firmware/magic_v3/README.md)，通电启动后短按 BOOT。设备本地保存指令，USB 串口可以增删。当前固件静音，和浏览器的指令库相互独立。

接收首屏先闪烁 340 ms，随后显示 500 ms 乱码，每 60 ms 固定一个字符。每行最多 17 字，每页两行，长文等待 4 秒自动翻页。多条指令时避免连续重复。

## 实体原型快速开始

实测主控为 YD-ESP32-S3 2022-V1.3 N16R8，显示模组为 2.8 TFT SPI 240×320 V1.2，使用 ILI9341 兼容初始化。下表仅适用于本次验证硬件。

| 模组引脚 | VCC | GND | CS | RESET | DC | SDI | SCK | LED | SDO |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 主控 | 3V3 | GND | 10 | 16 | 13 | 11 | 12 | 18 | 17 |

断电接线。上表对应 J1 旁路的 3.3 V 模组，先核实自己的供电配置。LED 接的是模块上的背光控制输入。裸屏不能照搬此接法。

在安装了 Python、PlatformIO Core 和本地宋体的 Windows 上，从仓库根目录执行以下命令。仅编译，不写入开发板。

```powershell
Set-Location firmware/magic_v3
python -m pip install Pillow pyserial
python font.py
pio run
```

仓库包含显示资源 logo.bin，字库和固件镜像需本地生成。其他系统可在 font.py 中改用有权使用、覆盖简体中文的字体。编译前先生成 glyphs.bin。首次烧录前备份原 Flash，核对板型、分区和串口。修改 platformio.ini 的两个端口，确认后执行 `pio run -t upload`。管理脚本与回归脚本也需按实际端口修改，默认 COM7。

### Windows 快捷入口

完成上面的字库生成步骤后，可使用根目录的两个脚本。默认使用用户目录下的 PlatformIO 虚拟环境和 COM7，使用前关闭串口监视器。

- [diagnose-logo.cmd](diagnose-logo.cmd) 检测工具链和串口并尝试编译，不写入闪存。结果保存在固件目录的 diagnose-logo.log。
- [flash-logo.cmd](flash-logo.cmd) 重新编译并检查 ESP32-S3 和 16 MB Flash。仅限已经使用本项目分区表、应用起始地址为 0x10000 的验证板。脚本直接写入应用区，不检查已有分区表。


## 已验证与待验证

v2 已目视确认屏幕点亮。旧版 v3（每行 11 字）在实机通过 16 MHz 像素回读、23 字分为 21＋2、忙时拒绝重复触发、串口增删和复位重启后的读取测试。当前居中标志版每行 17 字，35 字测试样例预期分为 33＋2，尚待实机复测。目标长条屏、音频、电池和外壳均在选型阶段。

| 路径 | 内容 |
| --- | --- |
| [firmware/magic_v3](firmware/magic_v3/) | 当前固件、字库生成、指令管理、串口回归脚本 |
| [firmware/ili9341_diag](firmware/ili9341_diag/) | v2 屏幕点亮与双 SPI 诊断 |
| [hardware/BL01](hardware/BL01/) | 背光 PWM 调试板草案，未打样，R1 默认空焊，不能直接当恒流驱动 |
| [docs](docs/README.md) | 设计记录、器件选型和样机截图 |

## 设计资料

[原型考据](docs/原型考据与制作方案.md) · [二创工程研究](docs/仓库2研究与借鉴.md) · [主控](docs/主控选型与打板方案.md) · [长条屏](docs/屏幕选型与国内采购.md) · [音频](docs/音频功放与扬声器选型.md) · [电源](docs/电池与电源管理选型.md)

参考了 [Rien-Prescript-Beeper](https://github.com/quantdrent/Rien-Prescript-Beeper)、[prescript-beeper](https://github.com/frogfenda/prescript-beeper) 和 [Prescript_Terminal](https://github.com/frogfenda/Prescript_Terminal) 的公开设计。屏幕寄存器配置参考 LCDWIKI MSP2807 例程。第三方项目及其素材的权利归各自权利人。本项目采用 [MIT 许可证](LICENSE)。
