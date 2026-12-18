cmake_minimum_required(VERSION 3.21)
project(Wanna VERSION 1.0.57 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)

# Qt 6 open source (LGPLv3), dynamic linking: DLL Qt ikut di folder
# install dan bisa diganti pengguna. WebEngine = Chromium (LGPLv2.1).
find_package(Qt6 6.5 REQUIRED COMPONENTS Widgets WebEngineWidgets Network Multimedia MultimediaWidgets)

# Frontend DITANAM di exe (Qt resource) — build terinstall tidak lagi
# bergantung folder frontend/ di samping exe (penyebab jendela kosong
# kalau payload installer tidak lengkap / path salah).
qt_add_resources(FRONTEND_RESOURCES frontend.qrc)
# Ikon exe (logo W) lewat resource Windows; tanpa ini ikon generik.
# Bahasa RC dinyalakan eksplisit supaya app.rc benar-benar
# tercompile masuk exe, bukan diam-diam dilewati generator.
if(WIN32)
    enable_language(RC)
    set(APP_ICON_RC src/app.rc)
endif()
add_executable(Wanna WIN32 src/main.cpp ${FRONTEND_RESOURCES} ${APP_ICON_RC})
target_link_libraries(Wanna PRIVATE
    Qt6::Widgets Qt6::WebEngineWidgets Qt6::Network
    Qt6::Multimedia Qt6::MultimediaWidgets)
if(WIN32)
    # shell32: SetCurrentProcessExplicitAppUserModelID.
    target_link_libraries(Wanna PRIVATE shell32)
endif()
set_target_properties(Wanna PROPERTIES OUTPUT_NAME "Wanna")

# Frontend shell + Talk lokal di samping exe (frontend/).
add_custom_command(TARGET Wanna POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_directory
        ${CMAKE_SOURCE_DIR}/frontend $<TARGET_FILE_DIR:Wanna>/frontend)

install(TARGETS Wanna RUNTIME DESTINATION .)
install(DIRECTORY frontend DESTINATION .)
