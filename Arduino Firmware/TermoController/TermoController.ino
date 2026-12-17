
#include "Device_state.h"


void setup() {
  Serial.begin(115200);


  protocol.clear();
  
  time_comp();
}

void loop() {
  
  time_comp(); // (evere): loop_time; (Run & Pause): total_time; (Run): protocol_time;
  com.chekCOM();
  
  double tempr = 0;

    thermocouple.get_temperature(tempr);
    Serial.println(tempr);

  // if(thermocouple.get_temperature(tempr)) {
  //   Serial.println(tempr);
  // } else {
  //   Serial.println(thermocouple.get_error());
  // }

  if(status == Status::Run || status == Status::Pause){
    thermocouple.compute(); //(ok): current_temperature; (err): current_temperature = 0, err, status; (t<0): current_temperature = 0;
    protocol.compute(); //(ok): current_temperature, setpoint_temperature, curent_step, curent_step_time; (err): status;
    pid.compute();
    pwm.compute();
    if(status == Status::Emergency  || status == Status::Finished){
      telemetry.compute();
      restart();
    }
    telemetry.compute();
  }

}

uint32_t prev_sistem_time = 0;
void time_comp(){
  uint32_t now = millis();
  if(prev_sistem_time == 0) prev_sistem_time = now;

  loop_time = now - prev_sistem_time;
  prev_sistem_time = now;

  if(status == Status::Run || status == Status::Pause) {
    total_time += loop_time;
  }
  if(status == Status::Run) {
    protocol_time += loop_time;
  }
}
