#pragma once
#include "Adafruit_MAX31855.h"


class Thermocouple{
public:
  static const uint8_t MAXCS = 10;

  static const uint32_t FAULT_TOLERANCE_MS = 3000;
private:
  Adafruit_MAX31855 adapter;

  char* err;

  uint32_t bad_time;
public:
  Thermocouple(int CS);

  Thermocouple();

  bool start();

  bool get_temperature(double&);

  char* get_error();

  void compute();

  void reset();
};

