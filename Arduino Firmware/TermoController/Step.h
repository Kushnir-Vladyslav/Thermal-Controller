#pragma once
#include "Arduino.h"

class Step{
  public:
    uint32_t time_sec = 1;
    uint16_t target_temp = 10;
    uint16_t err = 10;

    bool set(uint32_t time_sec, uint16_t target_temp, uint16_t err);
};
