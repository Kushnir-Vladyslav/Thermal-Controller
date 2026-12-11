#pragma once
#include "Adafruit_MAX31855.h"


class Thermocouple{
public:
  static const uint8_t MAXCS = 10;
private:
  Adafruit_MAX31855 adapter;

  char* err;

public:
  Thermocouple(int CS);

  Thermocouple();

  bool is_ready();

  bool get_temperature(double&);

  char* get_error();

  void compute();
};

