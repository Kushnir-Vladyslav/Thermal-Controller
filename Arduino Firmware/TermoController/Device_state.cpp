#include "Device_state.h"

const COM com = COM();

Status status = Status::Off;

char* last_error = "";

Protocol protocol;

PID pid;

Thermocouple thermocouple;

PWM pwm;

Telemetry telemetry;
StateTelemetry state_telemetry;

uint16_t current_temperature = 0;
uint16_t setpoint_temperature = 0;

uint8_t curent_step = 0;
uint32_t curent_step_time = 0;
uint16_t curent_step_err = 0;

uint32_t total_time = 0;
uint32_t protocol_time = 0;
uint32_t loop_time = 0;


void restart(){
  last_error = "";
  protocol.clear();
  pid.reset();
  thermocouple.reset();
  pwm.stop();
  telemetry.restart();
  state_telemetry.restart();
  current_temperature = 0;
  setpoint_temperature = 0;
  curent_step = 0;
  curent_step_time = 0;
  curent_step_err = 0;
  total_time = 0;
  protocol_time = 0;
  loop_time= 0;
  status = Status::Init;
}

