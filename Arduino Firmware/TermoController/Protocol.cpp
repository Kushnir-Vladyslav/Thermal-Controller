#include "Protocol.h"
#include "Device_state.h"

#include "Arduino.h"

bool Protocol::clear(){
  if(status == Status::Off || status == Status::Stop || status == Status::Finished || status == Status::Emergency){

    if (steps != NULL) {
      delete[] steps;
    }
    steps = NULL;
    num_steps = 0;
    is_zero_step_done = false;
    protocol_time = 0;

    total_time = 0;

    if (prep_steps != NULL) {
      delete[] prep_steps;
    }
    prep_steps = NULL;
    prep_steps_vait = 0;
    prep_steps_done = 0;
    is_change_current = false;
    chage_step = 0;

    status = Status::Init;
    return true;
  }
  return false;
}

void Protocol::reset_initiation(){
    if (prep_steps != NULL) {
      delete[] prep_steps;
    }
    prep_steps = NULL;
    prep_steps_vait = 0;
    prep_steps_done = 0;
    is_change_current = false;
    chage_step = 0;
}

bool Protocol::init_new_protocol(int num_steps){
  return init_new_protocol(num_steps, false, 0);
}

bool Protocol::init_new_protocol(int num_steps, bool is_cheng_current, int changr_step){
  if(num_steps < 2){
    return false;
  }

  this->prep_steps_vait = num_steps;

  if(is_cheng_current){
    if(changr_step < 1){
      return false;
    }

    this->is_change_current = is_cheng_current;
    this->chage_step = changr_step;
  }

  if(this->prep_steps != NULL){
    delete[] this->prep_steps;
  }
  this->prep_steps = new Step[num_steps];

  return true;
}

bool Protocol::set_step(int step_num, Step step){
  if(this->prep_steps_vait == 0){
    return false;
  }
  if(step_num < 0 || step_num >= this->prep_steps_vait){
    reset_initiation();
    return false;
  }
  
  this->prep_steps[step_num] = step;
  this->prep_steps_done++;

  if(this->prep_steps_vait == this->prep_steps_done){
    if(this->steps != NULL){
      delete[] this->steps;
    }

    this->steps = this->prep_steps_vait;
    this->prep_steps_vait = NULL;
    this->num_steps = this->prep_steps_vait;

    if(this->is_change_current){
      //потрібно закріпити поточний крок який повинен відповідати кроку chage_step і відняти від chage_step+1 час поточного.
      //Для цього потрібно створити функцію оцінки поточного стану та очікуваного
    }

    reset_initiation();
  }

  return true;
}


