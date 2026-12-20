#pragma once
#include "Arduino.h"

class StateTelemetry{
public:
  static const uint32_t TICK = 1000;
private:
  uint32_t next_tick = 0;
public:
  void compute();

  void restart();
};
