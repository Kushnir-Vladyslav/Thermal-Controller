#pragma once

#include "Step.h"
#include "PID.h"


class Protocol{
private:
  Step* steps = NULL;
  uint8_t num_steps = 0;
  bool is_zero_step_done = false;
  uint64_t protocol_time = 0;

  uint64_t total_time = 0;

  Step* prep_steps = NULL;
  uint8_t prep_steps_vait = 0;
  uint8_t prep_steps_done = 0;
  bool is_change_current = false;
  int chage_step = 0;

  void reset_initiation();

public:

  bool clear();

  bool init_new_protocol(int);

  bool init_new_protocol(int, bool, int);

  bool set_step(int, Step);

  void compute(); // реалізувати перерахунок кроку та очікуваної температури
};
