#pragma once

#include "Step.h"
#include "PID.h"


class Protocol{
public:
  static const uint32_t HEAT_CHECK_MS = 60000;
  static const uint16_t HEAT_MIN_RISE = 10;
private:
  Step* steps = NULL;
  uint8_t num_steps = 0;
  bool is_zero_step_done = false;
  uint32_t zero_step_time = 0;

  uint32_t heat_ref_time = 0;
  uint16_t heat_ref_temp = 0;
  bool heat_ref_set = false;

  Step* prep_steps = NULL;
  uint8_t prep_steps_vait = 0;
  uint8_t prep_steps_done = 0;
  bool is_change_current = false;
  int chage_step = 0;

  void reset_initiation();

  bool check_untouch();

public:

  bool clear();

  bool init_new_protocol(int);

  bool init_new_protocol(int, bool, int);

  const char* set_step(int, Step);

  void compute(); // реалізувати перерахунок кроку та очікуваної температури
};
