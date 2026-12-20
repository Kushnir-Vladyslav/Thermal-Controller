#pragma once 
#include "Arduino.h"

class PID{
public:
  static const uint8_t STEP = 250;
  static const uint8_t ZERO_STEP_POWER = 250;  
private:
  double kp, ki, kd;
  uint32_t time, last_time;
  double integr;
  uint16_t prev_temper;
public:

  PID();

  void compute();

  bool set(double, double, double);

  bool validate();

  void reset();
};

