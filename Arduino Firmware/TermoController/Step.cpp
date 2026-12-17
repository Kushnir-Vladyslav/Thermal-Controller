#include "Step.h"


bool Step::set(uint32_t time_sec, uint16_t target_temp, uint16_t err){
  if (time_sec == 0 || time_sec > UINT32_MAX / 1000) return false;
  if (target_temp <= 10) return false;
  if (err <= 10) return false;

  this->time_ms = time_sec * 1000;
  this->target_temp = target_temp;
  this->err = err;

  return true;
}

bool Step::set_zero_step(uint32_t time_sec, uint16_t target_temp){
  if (time_sec == 0 || time_sec > UINT32_MAX / 1000) return false;
  if (target_temp <= 10) return false;

  this->time_ms = time_sec * 1000;
  this->target_temp = target_temp;
  this->err = 0;

  return true;
}
