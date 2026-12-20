#include "StateTelemetry.h";
#include "Device_state.h";

void StateTelemetry::compute(){
  this->next_tick += loop_time;

  if(status == Status::Init || status == Status::Idle){
    if(this->next_tick < this->TICK) return;

    while(this->next_tick >= this->TICK){
      this->next_tick -= this->TICK;
    }

    com.print("S ");

    com.print((status == Status::Init) ? "INIT " : "IDLE ");

    double temper;

    if(thermocouple.get_temperature(temper)){
      com.print(temper);
      com.println(" -");
    } else {
      com.print("- ");
      com.println(thermocouple.get_error());
    }
  } else {
    this->next_tick = 0;
  }
}


void StateTelemetry::restart(){
  this->next_tick = 0;
}

