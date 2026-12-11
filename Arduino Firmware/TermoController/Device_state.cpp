#include "Device_state.h"

const COM com = COM();

Status status = Status::Off;

char* last_error = "";

Protocol protocol;

PID pid;

Thermocouple thermocouple;

PWM pwm;

uint16_t current_temperature = 0;
uint16_t setpoint_temperature = 0;

uint32_t total_time = 0;
uint32_t protocol_time = 0;
uint32_t loop_time = 0;


void restart(){
  status = Status::Init;
  last_error = "";
  protocol.clear();
  pid.reset();
  pwm.stop();
  current_temperature = 0;
  setpoint_temperature = 0;
  total_time = 0;
  protocol_time = 0;
  loop_time= 0;
}

