cmake_minimum_required(VERSION 3.22.1)
project("stemx_dsp" LANGUAGES CXX)

add_library(stemx_dsp SHARED stemx_dsp.cpp)

find_library(log-lib log)

target_link_libraries(stemx_dsp
    ${log-lib}
)
