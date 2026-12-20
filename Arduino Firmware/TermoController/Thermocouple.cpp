#include <SPI.h>
#include "Utile.h"
#include "Thermocouple.h"
#include "Device_state.h"

Thermocouple::Thermocouple(int CS) : adapter(CS), err(""), bad_time(0){
}

Thermocouple::Thermocouple() : adapter(MAXCS), err(""), bad_time(0){
}

bool Thermocouple::start(){
  return adapter.begin();
}

bool Thermocouple::get_temperature(double& tepmr){
  double t = adapter.readCelsius();
  
  // І гаряча, і холодна точка рівно 0.0: модуль MAX31855 не відповідає (MISO «в повітрі», немає живлення чи CS).
  if(t == 0.0 && adapter.readInternal() == 0.0){
    err = "NOCHIP";
    return false;
  }

  if(isnan(t)){
    uint8_t e = adapter.readError();
    if (e & MAX31855_FAULT_OPEN) {
      err = "PRC";
      return false;
    }
    if (e & MAX31855_FAULT_SHORT_GND) {
      err = "SCGRN";
      return false;
    }
    if (e & MAX31855_FAULT_SHORT_VCC) {
      err = "SCVCC";
      return false;
    } else {
      err = "SENSOR";
      return false;
    }
  } else {
    tepmr = t;
    return true;
  }
}

char* Thermocouple::get_error(){
  return err;
}

void Thermocouple::compute(){

  double tempr = 0;
  uint16_t cast_tempr = 0;

  if(get_temperature(tempr) && Utile::cast_double_to_uint16_x10(tempr, cast_tempr)){
    if(cast_tempr > 0){
      current_temperature = cast_tempr;
      bad_time = 0;
      return;
    } 
  }
  if (tempr < 0.1){
    err = "NEGT";
  }

  bad_time += loop_time;
  
  if(bad_time >= FAULT_TOLERANCE_MS){
    status = Status::Emergency;
    last_error = err;
  }
}

void Thermocouple::reset(){
  bad_time = 0;
}

