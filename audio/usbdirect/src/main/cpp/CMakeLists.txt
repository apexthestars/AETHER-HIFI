cmake_minimum_required(VERSION 3.22)
project(aether_usbdirect LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(aether_usbdirect SHARED
    aether_native.cpp
    usb_stream.cpp
    flac_source.cpp
    dr_flac_impl.cpp)

# dr_flac is third-party code with its own warnings; keep them out of our output. -O2 matters for decode speed.
set_source_files_properties(dr_flac_impl.cpp PROPERTIES COMPILE_OPTIONS "-w;-O2")

target_compile_options(aether_usbdirect PRIVATE -Wall -Wextra -fvisibility=hidden)

if(ANDROID)
    target_link_libraries(aether_usbdirect PRIVATE log)
endif()
