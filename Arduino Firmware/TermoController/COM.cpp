#include "COM.h"
#include "Arduino.h"
#include "float.h"
#include "Utile.h"
#include "Device_state.h"

const char* DELIM = " \r\n\0";

void COM::parsComand(){
  Serial.print("# ");
  Serial.println(comBuff);
  char* command = strtok(comBuff, DELIM);

  if(command == NULL) return;
  
  if(strcmp(command, "PROTO") == 0){ //завантаження протоколу шапка
    protocol_init();
  } else if(strcmp(command, "UPDATE") == 0){ //оновлення протоколу
    protocol_update();
  } else if(strcmp(command, "STEP") == 0){ //завантаження кроків
    set_step();
  } else if(strcmp(command, "PID") == 0){ //оновлення PID контролерру
    set_pid();
  } else if(strcmp(command, "START") == 0){ //Почати
    if (status == Status::Idle){
      double t = 0;
      if (!thermocouple.get_temperature(t)){ //свіжий відлік: з несправним датчиком запуск не починаємо
        ERR("NO_SENSOR");
      } else {
        status = Status::Run;
        OK();
      }
    } else if (status == Status::Init){
      ERR("NO_PROTO");
    } else {
      ERR("BAD_STATE");
    }
  } else if(strcmp(command, "PAUSE") == 0){ //Пауза
    if (status == Status::Run){
      status = Status::Pause;
      OK();
    } else {
      ERR("BAD_STATE");
    }
  } else if(strcmp(command, "RESUME") == 0){ //Відновлення
    if (status == Status::Pause){
      status = Status::Run;
      OK();
    } else {
      ERR("BAD_STATE");
    }
  } else if(strcmp(command, "STOP") == 0){ //Зупинити
    if (status == Status::Pause || status == Status::Run){
      status = Status::Stop;
      telemetry.compute();
      restart();
      OK();
    } else {
      ERR("BAD_STATE");
    }
  } else if(strcmp(command, "HELLO") == 0) { //підтвердження зєднання
    Serial.println("HELLO Termocontrol v:0.01");
  } else { //невідома команда
    Serial.println(command);
    ERR("UNKNOWN");
  }
}

void COM::chekCOM(){
  while(Serial.available() > 0){
    char c = Serial.read();

    if(isLiked){
      if(c == '\n'){
        ERR("BUF_OVERFLOW");
        isLiked = false;
        comBuffPoint = 0;
      }
      continue;
    }
    if(comBuffPoint >= comBuffSize) {
      isLiked = true;
      continue;
    }

    if (c == '\r') continue;

    comBuff[comBuffPoint++] = c;

    if(c == '\n') {
      if(comBuffPoint <= 1) ERR("EMPTY_COM");
      else {
        comBuff[comBuffPoint - 1] = '\0';
        parsComand();
      }
      comBuffPoint = 0;
    }
  }

}

void COM::protocol_init(){
  if(!(status == Status::Init || status == Status::Idle)){
    ERR("BAD_STATE");
    return;
  }

  double p, i, d;
  int size;

  if(!parse_double(strtok(NULL, DELIM), p) ||
    !parse_double(strtok(NULL, DELIM), i) ||
    !parse_double(strtok(NULL, DELIM), d) ||
    !parse_int16(strtok(NULL, DELIM), size)) {
      ERR("BAD_PARSE");
      return;
  }

  if(!pid.set(p, i, d)){
    ERR("BAD_PID");
    return;
  }

  if(!protocol.init_new_protocol(size)){
    ERR("BAD_INIT");
    return;
  }

  OK();
}

void COM::protocol_update(){
  if(!(status == Status::Run || status == Status::Pause)){
    ERR("BAD_STATE");
    return;
  }

  int size, change;

  if(!parse_int16(strtok(NULL, DELIM), size) ||
      !parse_int16(strtok(NULL, DELIM), change)) {
    ERR("BAD_PARSE");
    return;
  }

  if(change == -1){
    if(!protocol.init_new_protocol(size)){
      ERR("BAD_INIT");
      return;
    }
  } else {
    if(!protocol.init_new_protocol(size, true, change)){
      ERR("BAD_INIT");
      return;
    }
  }

  OK();
}

void COM::set_step(){
  int num_step;
  uint32_t step_time;
  double temp, err = 0;

  if(!parse_int16(strtok(NULL, DELIM), num_step) ||
      !parse_double(strtok(NULL, DELIM), temp) ||
      !parse_uint32(strtok(NULL, DELIM), step_time) ||
      (num_step != 0 && !parse_double(strtok(NULL, DELIM), err))){
    ERR("BAD_PARSE");
    return;
  }

  uint16_t converted_temp = 0, converted_err = 0;
  Step step;

  bool formal = num_step >= 0 && step_time != 0 && temp > 1 &&
      Utile::cast_double_to_uint16_x10(temp, converted_temp);

  bool ok = false;

  if(formal && num_step == 0){
    ok = step.set_zero_step(step_time, converted_temp);
  } else if (formal){
    ok = err > 1 &&
        Utile::cast_double_to_uint16_x10(err, converted_err) &&
        step.set(step_time, converted_temp, converted_err);
  }

  if(!ok){
    ERR("BAD_STEP");
    return;
  }

  const char* e = protocol.set_step(num_step, step);

  if(e == NULL) {
    OK();
    return;
  } else {
    ERR(e);
    return;
  }
}

void COM::set_pid(){
  double p, i, d;

    if(!parse_double(strtok(NULL, DELIM), p) ||
    !parse_double(strtok(NULL, DELIM), i) ||
    !parse_double(strtok(NULL, DELIM), d)) {
      ERR("BAD_PARSE");
      return;
  }

  if(pid.set(p, i, d)){
    OK();
  } else {
    ERR("BAD_PID");
  }
}

bool COM::parse_uint32(const char* s, uint32_t& out){
  if (s == nullptr || *s == '-' || *s == '\0') return false;
  const char* end;
  uint32_t v = strtoul(s, &end, 10);
  if (*end != '\0') return false;
  out = v;
  return true;
}

bool COM::parse_int32(const char* s, int32_t& out){
  if (s == nullptr || *s == '\0') return false;
  const char* end;
  int32_t v = strtol(s, &end, 10);
  if (*end != '\0') return false;
  out = v;
  return true;
}

bool COM::parse_uint16(const char* s, uint16_t& out){
  uint32_t v;
  if (!parse_uint32(s, v)) return false;
  if (v > UINT16_MAX) return false;
  out = (uint16_t)v;
  return true;
}

bool COM::parse_int16(const char* s, int16_t& out){
  int32_t v;
  if (!parse_int32(s, v)) return false;
  if (v > INT16_MAX || v < INT16_MIN) return false;
  out = (int16_t)v;
  return true;
}

bool COM::parse_double(const char* s, double& out){
  if (s == nullptr || *s == '\0') return false;
  const char* end;
  double v = strtod(s, &end);
  if (*end != '\0') return false;
  out = v;
  return true;
}

bool COM::parse_float(const char* s, float& out){
  double v;
  if (!parse_double(s, v)) return false;
  if (v < -FLT_MAX || v > FLT_MAX) return false;
  out = (float)v;
  return true;
}

void COM::OK(){
  Serial.println("OK");
}

void COM::ERR(char* code) {
  Serial.print("ERR ");
  Serial.println(code);
}


