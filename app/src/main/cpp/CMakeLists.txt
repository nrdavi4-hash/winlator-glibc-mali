
cmake_minimum_required(VERSION 3.22.1)

project(Winlator LANGUAGES C)

# Configuração de C
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

# Subprojetos
add_subdirectory(virglrenderer)
add_subdirectory(OpenXR-SDK)

# Biblioteca nativa
add_library(winlator SHARED
    xr/engine.c
    xr/framebuffer.c
    xr/input.c
    xr/main.c
    xr/math.c
    xr/renderer.c

    winlator/drawable.c
    winlator/gpu_image.c
    winlator/sysvshared_memory.c
    winlator/xconnector_epoll.c
    winlator/alsa_client.c
)

# Flags específicas da biblioteca
target_compile_options(winlator PRIVATE
    -Wno-unused-function
    -Wimplicit-function-declaration

    $<$<CONFIG:Release>:-O3>
    $<$<CONFIG:Release>:-DNDEBUG>
    $<$<CONFIG:Release>:-ffunction-sections>
    $<$<CONFIG:Release>:-fdata-sections>
)

# ARM64
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(winlator PRIVATE
        WINLATOR_ARM64=1
        WINLATOR_NEON=1
    )
endif()

# Bibliotecas Android
target_link_libraries(winlator
    PRIVATE
    log
    android
    jnigraphics
    openxr_loader
    aaudio
    EGL
    GLESv2
    GLESv3
)

# Remover seções não utilizadas
target_link_options(winlator PRIVATE
    $<$<CONFIG:Release>:-Wl,--gc-sections>
)
