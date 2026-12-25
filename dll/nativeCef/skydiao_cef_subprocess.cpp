// CEF 子进程入口：主进程通过 browser_subprocess_path 启动本 exe。
// 注意：本文件必须链接为 GUI 子系统（/SUBSYSTEM:WINDOWS /ENTRY:mainCRTStartup），
// 否则每个 CEF 子进程（renderer/gpu/network/utility...）都会弹出一个控制台窗口。
#ifndef NOMINMAX
#define NOMINMAX
#endif

#include "include/cef_app.h"

#include <windows.h>

int main(int argc, char* argv[]) {
    CefMainArgs mainArgs(GetModuleHandle(nullptr));
    return CefExecuteProcess(mainArgs, nullptr, nullptr);
}
