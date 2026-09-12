# Generates an ncnn online-SPIR-V shader source header.
# SHADER_SRC and SHADER_COMP_HEADER must be defined by the caller.

if (NOT DEFINED SHADER_SRC OR NOT DEFINED SHADER_COMP_HEADER)
    message(FATAL_ERROR "SHADER_SRC and SHADER_COMP_HEADER are required")
endif()

file(READ "${SHADER_SRC}" comp_data)
string(FIND "${comp_data}" "#version" version_start)
if (version_start LESS 0)
    message(FATAL_ERROR "Shader ${SHADER_SRC} has no #version directive")
endif()
string(SUBSTRING "${comp_data}" ${version_start} -1 comp_data)
string(REGEX REPLACE "\n +" "\n" comp_data "${comp_data}")

get_filename_component(shader_name "${SHADER_SRC}" NAME_WE)
file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/${shader_name}.text2hex.txt" "${comp_data}")
file(READ "${CMAKE_CURRENT_BINARY_DIR}/${shader_name}.text2hex.txt" comp_data_hex HEX)
string(REGEX REPLACE "([0-9a-f][0-9a-f])" "0x\\1," comp_data_hex "${comp_data_hex}")
string(FIND "${comp_data_hex}" "," tail_comma REVERSE)
string(SUBSTRING "${comp_data_hex}" 0 ${tail_comma} comp_data_hex)

file(WRITE "${SHADER_COMP_HEADER}"
    "static const char ${shader_name}_comp_data[] = {${comp_data_hex}};\n"
)
