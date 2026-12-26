cmake_minimum_required(VERSION 3.18.1)
project(diagnostico CXX)
add_library(diagnostico SHARED diagnostico.cpp)
target_compile_options(diagnostico PRIVATE -O2 -Wall -Wextra -fno-exceptions -fno-rtti)
