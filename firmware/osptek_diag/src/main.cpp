#include <Arduino.h>
#include <driver/spi_master.h>
#include "init.h"

constexpr int RST=16, CLK=15, DC=14, D0PIN=13, D1PIN=12, D2PIN=11, D3PIN=10;
constexpr int TE=9, TRST=42, TSCL=41, TSDA=40, TINT=39, BL=38, CS=47;
constexpr int W=560, H=170, ROWS=10;
static_assert(H%ROWS==0 && sizeof(xy)/sizeof(*xy)==29);
static spi_device_handle_t lcd;
DMA_ATTR static uint16_t pixels[W*ROWS];
static uint32_t nextFrame;
static int stage=0, cursor=0, duty=48;
const char* labels[]={"RED","GREEN","BLUE","WHITE","BLACK","BARS","MOTION"};

static void check(esp_err_t err) {
  if (err==ESP_OK) return;
  ledcWrite(0,0);
  Serial.printf("SPI failed: %s\n",esp_err_to_name(err));
  for (;;) delay(1000);
}

// Single-line opcode and 24-bit address. Only RGB565 uses four data lines.
static void sendReg(uint8_t reg,const void* data=nullptr,size_t bytes=0,bool quad=false) {
  spi_transaction_t t={};
  t.cmd=quad?0x32:0x02;
  t.addr=uint32_t(reg)<<8;
  t.length=bytes*8;
  t.tx_buffer=bytes?data:nullptr;
  if (quad) t.flags=SPI_TRANS_MODE_QIO;
  check(spi_device_polling_transmit(lcd,&t));
}
static void startPanel() {
  ledcWrite(0,0);
  digitalWrite(RST,HIGH); delay(20);
  digitalWrite(RST,LOW); delay(30);
  digitalWrite(RST,HIGH); delay(150);
  const uint8_t rgb=0, format=0x55;
  sendReg(0x36,&rgb,1);
  sendReg(0x3A,&format,1);
  for (const auto &c:xy) {
    sendReg(c.reg,c.data,c.len);
    if(c.wait) delay(c.wait);
  }
  Serial.println("XY sent, 560x170 QSPI 10 MHz. TX only, inspect screen.");
}
static uint16_t pattern(int x,int y) {
  constexpr uint16_t colors[]={0xf800,0x07e0,0x001f,0xffff,0,0xffe0,0x07ff,0xf81f};
  if(stage<5) return colors[stage];
  if(!x||!y||x==W-1||y==H-1) return 0xffff;
  if(x<26 && y<26 && x+y<28) return 0xffe0;
  if(x>=W-18 && y>=H-18) return 0xf81f;
  if(stage==6) return abs(x-cursor)<4?0xffff:((x%40==0||y%20==0)?0x0421:0x0008);
  if(y<30) return 0;
  if(y<131) return colors[x/70];
  int v=x*255/(W-1);
  return (v>>3)<<11 | (v>>2)<<5 | (v>>3);
}
static void frame() {
  const uint8_t col[]={0,0,2,47};
  for(int y=0;y<H;y+=ROWS) {
    const uint8_t row[]={0,uint8_t(y),0,uint8_t(y+ROWS-1)};
    for(int i=0;i<W*ROWS;i++)
      pixels[i]=__builtin_bswap16(pattern(i%W,y+i/W));
    sendReg(0x2a,col,4);
    sendReg(0x2b,row,4);
    sendReg(y?0x3c:0x2c,pixels,sizeof pixels,true);
  }
}
static void show(int n) {
  stage=n;
  Serial.printf("%d %s\n",stage,labels[stage]);
  frame();
  ledcWrite(0,duty);
  nextFrame=millis()+(n<5?1500:n==5?4500:80);
}
void setup() {
  Serial.begin(115200);
  ledcSetup(0,5000,8); ledcWrite(0,0); ledcAttachPin(BL,0);
  pinMode(RST,OUTPUT);
  for(int p:{DC,TE,TINT,TSCL,TSDA}) pinMode(p,INPUT);
  pinMode(TRST,OUTPUT); digitalWrite(TRST,HIGH);
  spi_bus_config_t bus={};
  bus.sclk_io_num=CLK; bus.mosi_io_num=D0PIN; bus.miso_io_num=D1PIN;
  bus.quadwp_io_num=D2PIN; bus.quadhd_io_num=D3PIN;
  bus.data4_io_num=bus.data5_io_num=bus.data6_io_num=bus.data7_io_num=-1;
  bus.max_transfer_sz=sizeof pixels;
  check(spi_bus_initialize(SPI2_HOST,&bus,SPI_DMA_CH_AUTO));
  spi_device_interface_config_t dev={};
  dev.command_bits=8; dev.address_bits=24; dev.mode=0;
  dev.clock_speed_hz=10000000; dev.spics_io_num=CS;
  dev.flags=SPI_DEVICE_HALFDUPLEX; dev.queue_size=1;
  check(spi_bus_add_device(SPI2_HOST,&dev,&lcd));
  startPanel(); show(0);
}
static bool hold=false;
void loop() {
  if(Serial.available()) {
    int c=Serial.read();
    if(c>='0'&&c<='6') {hold=c!='6';show(c-'0');}
    if(c=='r') {hold=false;startPanel();show(0);}
    if(c=='+'||c=='-'||c=='b') {
      duty=c=='b'?0:constrain(duty+(c=='+'?16:-16),0,128);
      ledcWrite(0,duty);Serial.printf("BL %d/255\n",duty);
    }
  }
  if(!hold && int32_t(millis()-nextFrame)>=0) {
    if(stage<6) show(stage+1);
    else {cursor=(cursor+8)%W;frame();nextFrame=millis()+40;}
  }
  delay(1);
}
