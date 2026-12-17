#pragma once
#include "Arduino.h"

class Step{
  public:
    uint32_t time_ms = 1000;
    uint16_t target_temp = 10;
    uint16_t err = 10;

    bool set(uint32_t, uint16_t, uint16_t );

    bool set_zero_step(uint32_t, uint16_t);
};
