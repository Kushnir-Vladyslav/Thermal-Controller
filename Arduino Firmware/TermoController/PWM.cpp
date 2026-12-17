#include "PWM.h"
#include "Device_state.h"

PWM::PWM(){
  pinMode(PWM::SSR_PIN, OUTPUT);
  digitalWrite(PWM::SSR_PIN, LOW);
}

bool PWM::set_time_on(uint16_t time_on){
  if(time_on > PWM::WINDOW) return false;
  this->time_on = time_on;
  return true;
}

void PWM::compute(){
  if(status != Status::Run && status != Status::Pause){
    digitalWrite(PWM::SSR_PIN, LOW);
    return;
  }
  this->time_total += loop_time;

  digitalWrite(PWM::SSR_PIN, this->time_total % PWM::WINDOW < this->time_on ? HIGH : LOW);
}

void PWM::stop(){
  time_total = 0;
  time_on = 0;

  digitalWrite(PWM::SSR_PIN, LOW);
}
