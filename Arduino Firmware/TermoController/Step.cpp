#include "Step.h"


bool Step::set(uint32_t time_sec, uint16_t target_temp, uint16_t err){
  if (time_sec == 0) return false;
  if (target_temp <= 10) return false;
  if (err <= 10) return false;

  this->time_sec = time_sec;
  this->target_temp = target_temp;
  this->err = err;

  return true;
}
