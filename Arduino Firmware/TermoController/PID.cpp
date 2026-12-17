#include "PID.h"
#include "Device_state.h"


PID::PID() : 
kp(1), ki(1), kd(1),
time(0), last_time(0),
integr(0), prev_temper(0)
{

}

void PID::compute(){
  if(status != Status::Run && status != Status::Pause) return;

  this->time += loop_time;
  uint32_t delta = this->time - this->last_time;
  if(delta >= PID::STEP){
    this->last_time = this->time;

    int error = current_temperature - setpoint_temperature;
    double p = this->kp * error;

    integr += (this->ki * error * delta) / 1000;
    integr = max(0, min(integr, PWM::WINDOW));

    double d = (prev_temper != 0) ? - this->kd * (current_temperature - prev_temper) / ((double)delta / 1000) : 0;
    prev_temper = current_temperature;

    pwm = max(0, min(p + integer + d, PWM::WINDOW))
  }
}

bool PID::set(double p, double i, double d){
  if(p < 0 || p > 1000) {
    return false;
  }
    if(i < 0 || i > 50) {
    return false;
  }
    if(d < 0 || d > 500) {
    return false;
  }

  this->kp = p;
  this->ki = i;
  this->kd = d;

  return true;
}

bool PID::validate(){
  if(this->kp < 0 || this->kp > 1000) {
    return false;
  }
  if(this->ki < 0 || this->ki > 50) {
    return false;
  }
  if(this->kd < 0 || this->kd > 500) {
    return false;
  }

  return true;
}

void PID::reset(){
  this->kp = 1;
  this->ki = 1;
  this->kd = 1;

  this->time = 0;
  this->last_time = 0;

  this->integr = 0;
  this->prev_temper = 0;
}

