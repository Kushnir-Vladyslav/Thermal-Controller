#include "Utile.h"

bool Utile::cast_double_to_uint16_x10(double v, uint16_t& out){
  if (v < 0.1 || v > UINT16_MAX / 10) return false;
  out = (uint16_t)lround(v * 10);
  return true;
}

bool Utile::cast_double_to_int16_x10(double v, int16_t& out){
  if (v < INT16_MIN / 10 || v > INT16_MAX / 10) return false;
  out = (int16_t)lround(v * 10);
  return true;
}

bool Utile::cast_uint16_to_double_x01(uint16_t v, double& out){
  out = v;
  out /= 10;
  return true;
}

bool Utile::cast_int16_to_double_x01(int16_t v, double& out){
  out = v;
  out /= 10;
  return true;
}

