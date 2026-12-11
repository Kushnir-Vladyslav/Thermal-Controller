#include <SPI.h>
#include "Utile.h"
#include "Thermocouple.h"
#include "Device_state.h"

Thermocouple::Thermocouple(int CS) : adapter(CS), err(""){
}

Thermocouple::Thermocouple() : adapter(MAXCS), err(""){
}

bool Thermocouple::is_ready(){
  return adapter.begin();
}

bool Thermocouple::get_temperature(double& tepmr){
  double t = adapter.readCelsius();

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
    status = Status::Emergency;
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

  if(get_temperature(tempr)){
    uint16_t cast_tempr;
    if(Utile::cast_double_to_uint16_x10(tempr, cast_tempr)) current_temperature = cast_tempr;
    else current_temperature = 0;
  } else {
    current_temperature = 0;
    status = Status::Emergency;
    last_error = err;
  }
}

