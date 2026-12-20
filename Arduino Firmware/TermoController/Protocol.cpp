#include "Protocol.h"
#include "Device_state.h"

#include "Arduino.h"

bool Protocol::clear(){
  if(status == Status::Off || status == Status::Stop || status == Status::Finished || status == Status::Emergency){

    if (this->steps != NULL) {
      delete[] this->steps;
    }
    this->steps = NULL;
    this->num_steps = 0;
    this->is_zero_step_done = false;
    this->zero_step_time = 0;

    heat_ref_time = 0;
    heat_ref_temp = 0;
    heat_ref_set = false;

    if (this->prep_steps != NULL) {
      delete[] this->prep_steps;
    }
    this->prep_steps = NULL;
    this->prep_steps_vait = 0;
    this->prep_steps_done = 0;
    this->is_change_current = false;
    this->chage_step = 0;

    status = Status::Init;
    return true;
  }
  return false;
}

void Protocol::reset_initiation(){
  if (this->prep_steps != NULL) {
    delete[] this->prep_steps;
  }
  this->prep_steps = NULL;
  this->prep_steps_vait = 0;
  this->prep_steps_done = 0;
  this->is_change_current = false;
  this->chage_step = 0;
}

bool Protocol::check_untouch(){
  if(!heat_ref_set){
    if(current_temperature == 0) return false;
    this->heat_ref_time = protocol_time;
    this->heat_ref_temp = current_temperature;
    this->heat_ref_set = true;
    return false;
  }
  if(current_temperature - this->heat_ref_temp > this->HEAT_MIN_RISE){
    this->heat_ref_time = protocol_time;
    this->heat_ref_temp = current_temperature;
    return false;
  }
  if(protocol_time - this->heat_ref_time < this-> HEAT_CHECK_MS) return false;
  return true;
}

bool Protocol::init_new_protocol(int num_steps){
  return init_new_protocol(num_steps, false, 0);
}

bool Protocol::init_new_protocol(int num_steps, bool is_cheng_current, int changr_step){
  this->reset_initiation();

  if(num_steps < 1){
    return false;
  }

  this->prep_steps_vait = num_steps;

  if(is_cheng_current){
    if(changr_step < 1 || changr_step >= num_steps - 1){
      this->reset_initiation();
      return false;
    }

    this->is_change_current = is_cheng_current;
    this->chage_step = changr_step;
  }

  this->prep_steps = new Step[num_steps];

  if(this->prep_steps == NULL){
    this->reset_initiation();
    return false;
  }
  
  return true;
}

const char* Protocol::set_step(int step_num, Step step){
  if(this->prep_steps_vait == 0){
    return "Not_INIT_PROT";
  }
  if(step_num < 0 || step_num >= this->prep_steps_vait){
    reset_initiation();
    return "BAD_STEP";
  }
  if(step_num != prep_steps_done){
    int done = prep_steps_done;
    reset_initiation();
    if(step_num < prep_steps_done) return "LOST_STEP";
    else return "DOUBLE_INIT_STEP"; 
  }
  
  this->prep_steps[step_num] = step;
  this->prep_steps_done++;

  if(this->prep_steps_done < this->prep_steps_vait) {
    return NULL;
  }


  if(this->is_change_current && this->chage_step >= 1){
    if(status != Status::Run && status != Status::Pause) {
      this->reset_initiation();
      return "BAD_STATE";
    }
    if(curent_step != this->chage_step){
      this->reset_initiation();
      return "STEP_CHANGED";
    }

    Step& chaned_step = this->prep_steps[this->chage_step];
    Step& next_step = this->prep_steps[this->chage_step + 1];

    if(curent_step_time > next_step.time_ms){
      reset_initiation();
      return "BAD_CHANG_TIME";
    }

    chaned_step.time_ms = curent_step_time;
    next_step.time_ms -= curent_step_time;
    chaned_step.target_temp = setpoint_temperature;
  }

  if(this->steps != NULL){
    delete[] this->steps;
  }

  this->steps = this->prep_steps;
  this->prep_steps = NULL;
  this->num_steps = this->prep_steps_vait;

  reset_initiation();
  if(status == Status::Init) {
    status = Status::Idle;
  }

  return NULL;
}

void Protocol::compute(){
  if(status != Status::Run && status != Status::Pause) return;

  if(!this->is_zero_step_done){
    setpoint_temperature = this->steps[0].target_temp;
    curent_step = 0;
    curent_step_time = protocol_time;

    if(current_temperature >= this->steps[0].target_temp){
      this->is_zero_step_done = true;
      this->zero_step_time = protocol_time;
    } else if(protocol_time >= this->steps[0].time_ms){
      status = Status::Emergency;
      last_error = "TIMEOUT";
      return;
    }

    if(!this->is_zero_step_done && check_untouch()){
      status = Status::Emergency;
      last_error = "UNTOUCH";
      return;
    }
  }
  if(this->is_zero_step_done){
    uint8_t step = 1;
    uint32_t remaining_time = protocol_time - this->zero_step_time;

    while (this->num_steps > step && this->steps[step].time_ms <= remaining_time){
      remaining_time -= this->steps[step].time_ms;
      step++;
    }
    if(this->num_steps <= step){
      status = Status::Finished;
      setpoint_temperature = 0;
      return;
    }

    int32_t start_temper, end_temper, midle_temp;

    start_temper = this->steps[step - 1].target_temp;
    end_temper = this->steps[step].target_temp;

    double time_point = (double)remaining_time / (this->steps[step].time_ms);

    setpoint_temperature = (uint16_t)lround(time_point * (end_temper - start_temper) + start_temper);
    curent_step = step;
    curent_step_time = remaining_time;
    curent_step_err = this->steps[step].err;

    if(abs((int32_t)setpoint_temperature - (int32_t)current_temperature) > curent_step_err){
      status = Status::Emergency;
      last_error = "DEV";
      return;
    }
  }
}



