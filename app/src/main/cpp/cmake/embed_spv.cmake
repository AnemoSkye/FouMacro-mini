# Pure CMake script to convert a SPIR-V binary into a C++ header byte array.
# Usage: cmake -DIN_SPV=... -DOUT_HDR=... -DVAR_NAME=... -P embed_spv.cmake

if(NOT DEFINED IN_SPV OR NOT DEFINED OUT_HDR OR NOT DEFINED VAR_NAME)
    message(FATAL_ERROR "embed_spv.cmake requires IN_SPV, OUT_HDR, and VAR_NAME")
endif()

file(READ "${IN_SPV}" HEX_DATA HEX)
string(LENGTH "${HEX_DATA}" HEX_LEN)

set(OUT_LINES "#pragma once\n#include <cstdint>\n#include <cstddef>\n\n")
string(APPEND OUT_LINES "alignas(4) static constexpr uint8_t ${VAR_NAME}[] = {\n")

set(COL 0)
set(IDX 0)
set(CHUNK "")
math(EXPR LAST_POS "${HEX_LEN} - 2")

if(HEX_LEN GREATER 0)
    while(IDX LESS HEX_LEN)
        string(SUBSTRING "${HEX_DATA}" ${IDX} 2 BYTE_HEX)
        string(APPEND CHUNK "0x${BYTE_HEX},")
        math(EXPR IDX "${IDX} + 2")
        math(EXPR COL "${COL} + 1")
        if(COL EQUAL 16)
            string(APPEND OUT_LINES "    ${CHUNK}\n")
            set(CHUNK "")
            set(COL 0)
        endif()
    endwhile()
    if(COL GREATER 0)
        string(APPEND OUT_LINES "    ${CHUNK}\n")
    endif()
endif()

string(APPEND OUT_LINES "};\nstatic constexpr size_t ${VAR_NAME}_size = sizeof(${VAR_NAME});\n")
file(WRITE "${OUT_HDR}" "${OUT_LINES}")
