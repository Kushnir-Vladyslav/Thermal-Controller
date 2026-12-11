#pragma once
#include "Arduino.h"

class PWM{
public:
  static const uint16_t WINDOW = 1000;
  static const uint8_t SSR_PIN = 7;
private:
  uint32_t time_total = 0;
  uint16_t time_on = 0;
public:
  PWM();
  
  bool set_time_on(uint16_t);

  void compute();

  void stop();
};