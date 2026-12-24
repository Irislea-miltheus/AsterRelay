#pragma once
#include <Arduino.h>
#include <SPI.h>
#include <initializer_list>

// MSP2807, four-wire SPI. SDO on GPIO17.
constexpr int CS=10, DC=13, RST=16, BL=18, CLK=12, MOSI_PIN=11;
constexpr int W=320, H=240, KEY=0;

constexpr int RD=17;
void start(uint8_t op){
  digitalWrite(CS,LOW); digitalWrite(DC,LOW);
  SPI.transfer(op); digitalWrite(DC,HIGH);
}
void cmd(uint8_t op,std::initializer_list<uint8_t> bytes={}){
  start(op); for(auto b:bytes) SPI.transfer(b);
  digitalWrite(CS,HIGH);
}
void resetPanel(){
  digitalWrite(RST,HIGH);delay(50);digitalWrite(RST,LOW);delay(60);
  digitalWrite(RST,HIGH);delay(200);
}
void initPanel(){
  cmd(0x01);delay(180);
  // LCDWIKI_SPI ILI9341 register profile, then landscape.
  cmd(0xf6,{1,1,0}); cmd(0xcf,{0,0x81,0x30});
  cmd(0xed,{0x64,3,0x12,0x81});cmd(0xe8,{0x85,0x10,0x78});
  cmd(0xcb,{0x39,0x2c,0,0x34,2});cmd(0xf7,{0x20});cmd(0xea,{0,0});
  cmd(0xb0,{0});cmd(0xb4,{0});cmd(0xc0,{0x21});cmd(0xc1,{0x11});
  cmd(0xc5,{0x3f,0x3c});cmd(0xc7,{0xb5});cmd(0x36,{0x88});
  cmd(0x3a,{0x55});cmd(0xb1,{0,0x1b});cmd(0x36,{0x48});
  cmd(0xf2,{0});cmd(0x26,{1});
  cmd(0xe0,{15,38,36,11,14,9,84,168,70,12,23,9,15,7,0});
  cmd(0xe1,{0,25,27,4,16,7,42,71,57,3,6,6,48,56,15});
  cmd(0xb7,{7});cmd(0x11);delay(160);cmd(0x29);delay(60);
  cmd(0x36,{0x28});
}
