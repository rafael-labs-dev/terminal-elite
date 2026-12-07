cmake_minimum_required(VERSION 3.16)
project(terminal_elite_engine LANGUAGES C)

add_library(elite_engine STATIC
    native/elite_pty.c
    native/elite_screen.c
    native/elite_session.c)
set_target_properties(elite_engine PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED YES
    C_EXTENSIONS NO
    C_VISIBILITY_PRESET hidden
    POSITION_INDEPENDENT_CODE YES)
target_include_directories(elite_engine PUBLIC native)
target_compile_options(elite_engine PRIVATE -Wall -Wextra -Werror)

include(CTest)
if(BUILD_TESTING AND NOT CMAKE_CROSSCOMPILING)
    foreach(test IN ITEMS pty screen session vt history unicode reflow sgr query)
        add_executable(${test}_smoke tests/${test}_smoke.c)
        target_link_libraries(${test}_smoke PRIVATE elite_engine)
        target_compile_options(${test}_smoke PRIVATE -UNDEBUG -Wall -Wextra -Werror)
        add_test(NAME ${test}_smoke COMMAND ${test}_smoke)
        set_tests_properties(${test}_smoke PROPERTIES TIMEOUT 10)
    endforeach()
    if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
        add_executable(geometry_smoke tests/geometry_smoke.c)
        target_link_libraries(geometry_smoke PRIVATE elite_engine)
        target_compile_options(geometry_smoke PRIVATE -UNDEBUG -Wall -Wextra -Werror)
        target_link_options(geometry_smoke PRIVATE -Wl,--wrap=elite_pty_resize -Wl,--wrap=elite_screen_resize_copy)
        add_test(NAME geometry_smoke COMMAND geometry_smoke)
        set_tests_properties(geometry_smoke PROPERTIES TIMEOUT 10)
        add_executable(process_group_smoke tests/process_group_smoke.c)
        target_link_libraries(process_group_smoke PRIVATE elite_engine)
        target_compile_options(process_group_smoke PRIVATE -UNDEBUG -Wall -Wextra -Werror)
        add_test(NAME process_group_smoke COMMAND process_group_smoke)
        set_tests_properties(process_group_smoke PROPERTIES TIMEOUT 15)
    endif()
    add_executable(screen_stress tests/screen_stress.c)
    target_link_libraries(screen_stress PRIVATE elite_engine)
    target_compile_options(screen_stress PRIVATE -UNDEBUG -Wall -Wextra -Werror)
    add_test(NAME screen_stress COMMAND screen_stress)
    set_tests_properties(screen_stress PROPERTIES TIMEOUT 30)
endif()

if(ANDROID)
    option(ELITE_BUILD_JNI "Build Java/JNI bridge" ON)
else()
    option(ELITE_BUILD_JNI "Build Java/JNI bridge" OFF)
endif()
if(ELITE_BUILD_JNI)
    add_library(elite_jni SHARED native/elite_jni.c)
    find_package(Threads REQUIRED)
    target_link_libraries(elite_jni PRIVATE elite_engine Threads::Threads)
    target_compile_options(elite_jni PRIVATE -Wall -Wextra -Werror)
    set_target_properties(elite_jni PROPERTIES C_STANDARD 11 C_STANDARD_REQUIRED YES
        C_EXTENSIONS NO C_VISIBILITY_PRESET hidden)
    if(NOT ANDROID)
        find_package(JNI REQUIRED)
        target_include_directories(elite_jni PRIVATE ${JNI_INCLUDE_DIRS})
    endif()
endif()
