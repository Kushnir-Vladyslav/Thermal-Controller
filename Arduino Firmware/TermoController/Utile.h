#pragma once
#include "Arduino.h"


class Utile{
public:

  static bool cast_double_to_uint16_x10(double v, uint16_t& out);

  static bool cast_double_to_int16_x10(double v, int16_t& out);

  static bool cast_uint16_to_double_x01(uint16_t v, double& out);

  static bool cast_int16_to_double_x01(int16_t v, double& out);

};


