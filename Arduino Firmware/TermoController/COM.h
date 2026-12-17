#pragma once
#include "Arduino.h"


class COM{
  private:

    unsigned const static int comBuffSize = 64;
    char comBuff[comBuffSize];
    unsigned int comBuffPoint = 0;
    bool isLiked = false;

  public:

    COM(){}

    void chekCOM();

    void static OK();

    void static ERR(char*);

    template <typename T>
    void print(T s){
      Serial.print(s);
    }
    

    template <typename T>
    void println(T s){
      Serial.println(s);
    }

  private:

    void protocol_init();

    void protocol_update();

    void set_step();

    void set_pid();

    void parsComand();

    static bool parse_uint32(const char* s, uint32_t& out);

    static bool parse_int32(const char* s, int32_t& out);

    static bool parse_uint16(const char* s, uint16_t& out);

    static bool parse_int16(const char* s, int16_t& out);

    static bool parse_double(const char* s, double& out);

    static bool parse_float(const char* s, float& out);

    
};













