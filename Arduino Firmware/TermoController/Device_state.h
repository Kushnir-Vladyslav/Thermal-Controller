#pragma once

#include "COM.h"
#include "PWM.h"
#include "PID.h"
#include "Status.h"
#include "Protocol.h"
#include "Telemetry.h"
#include "Thermocouple.h"
#include "StateTelemetry.h";



#include "Arduino.h"


extern const COM com;

extern char* last_error;

extern Status status;

extern Protocol protocol;

extern PID pid;

extern Thermocouple thermocouple;

extern PWM pwm;

extern Telemetry telemetry;

extern StateTelemetry state_telemetry;

extern uint16_t current_temperature;
extern uint16_t setpoint_temperature;

extern uint32_t total_time;
extern uint32_t protocol_time;
extern uint32_t loop_time;

extern uint8_t curent_step;
extern uint32_t curent_step_time;
extern uint16_t curent_step_err;


void restart();

