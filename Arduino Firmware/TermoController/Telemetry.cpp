#include "Telemetry.h";
#include "Device_state.h";

void Telemetry::compute(){
  if((status == Status::Run || status == Status::Pause) && total_time >= this->next_tick 
  || status == Status::Finished || status == Status::Emergency){
    while(total_time >= this->next_tick){
      this->next_tick += this->TICK;
    }

    com.print("T ");

    com.print((double)total_time / 1000);
    com.print(" ");

    com.print((double)protocol_time / 1000);
    com.print(" ");

    com.print((double)curent_step_time / 1000);
    com.print(" ");

    com.print(curent_step);
    com.print(" ");

    com.print((double)setpoint_temperature / 10);
    com.print(" ");

    com.print((double)current_temperature / 10);
    com.print(" ");

    if(curent_step == 0){
      com.print("- ");
    } else {
      com.print((double)curent_step_err / 10);
      com.print(" ");
    }

    if(status == Status::Pause) {
      com.print("1 ");
    } else {
      com.print("0 ");
    }

    if(status == Status::Run || status == Status::Pause) {
      com.println("RUN");
    } else if(status == Status::Finished){
      com.println("DONE");
    } else if (status == Status::Emergency) {
      com.print("ALARM ");
      com.println(last_error);
    } else {
      com.println("NON");
    }
  }
}


void Telemetry::restart(){
  this->next_tick = 0;
}

