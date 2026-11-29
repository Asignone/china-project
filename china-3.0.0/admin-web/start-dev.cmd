@echo off
chcp 936 >nul
setlocal EnableExtensions EnableDelayedExpansion
title 执瓷管理后台 - 前端开发服务器
cd /d "%~dp0"

rem ===========================================================================
rem  执瓷 PC 管理后台 · 前端开发启动器（Windows 双击即用）
rem
rem  为什么需要它：
rem    1. 本工程用 pnpm + corepack 锁定版本（packageManager: pnpm@10.34.9），
rem       机器上没有 pnpm 时 pnpm dev 会直接报“命令不存在”；
rem    2. 首次拉取代码没有 node_modules，必须先 install，否则 vite 找不到；
rem    3. 双击即可启动，不必记 cd 路径与命令，也不用担心 Node 版本踩坑。
rem
rem  用法：
rem    start-dev.cmd                启动（自动装依赖、自动开浏览器）
rem    start-dev.cmd --port 5180    指定端口（默认 5173）
rem    start-dev.cmd --no-open      启动但不自动打开浏览器
rem    start-dev.cmd --check        只做环境自检，不启动服务
rem
rem  编码说明：本文件必须以 GBK（ANSI / 代码页 936）保存。cmd 在 chcp 生效前
rem  就按系统代码页逐行解析，若存成 UTF-8，中文会被切断导致整行错位、乱码报错。
rem  用 VSCode 修改后请另存为 GBK，或改完执行：iconv -f UTF-8 -t GBK 文件
rem ===========================================================================

set "PORT=5173"
set "OPEN=1"
set "CHECK_ONLY=0"
set "NEED_INSTALL=0"
set "PORT_BUSY=0"

rem ---------------------------- 参数解析 ----------------------------
:parse_args
if "%~1"=="" goto check_node
if /i "%~1"=="--check"   goto arg_check
if /i "%~1"=="--no-open" goto arg_noopen
if /i "%~1"=="--port"    goto arg_port
if /i "%~1"=="-h"        goto usage
if /i "%~1"=="--help"    goto usage
echo   [参数] 未知参数：%~1
goto usage

:arg_check
set "CHECK_ONLY=1"
shift
goto parse_args

:arg_noopen
set "OPEN=0"
shift
goto parse_args

:arg_port
if "%~2"=="" (
  echo   [参数] --port 后面缺少端口号
  goto usage
)
set "PORT=%~2"
shift
shift
goto parse_args

rem ---------------------------- 1. Node ----------------------------
:check_node
where node >nul 2>nul
if errorlevel 1 goto no_node

for /f "delims=" %%v in ('node -v 2^>nul') do set "NODE_VER=%%v"
set "NODE_TRIM=!NODE_VER:v=!"
for /f "tokens=1 delims=." %%a in ("!NODE_TRIM!") do set "NODE_MAJOR=%%a"
if not "!NODE_MAJOR!"=="22" set "NODE_BAD=1"

rem ---------------------------- 2. pnpm ----------------------------
:check_pnpm
where pnpm >nul 2>nul
if errorlevel 1 goto bootstrap_pnpm

for /f "delims=" %%v in ('pnpm -v 2^>nul') do set "PNPM_VER=%%v"
goto check_deps

:bootstrap_pnpm
echo   [环境] 未检测到 pnpm，尝试通过 corepack 启用 …
where corepack >nul 2>nul
if errorlevel 1 goto no_pnpm
call corepack enable pnpm >nul 2>nul
call corepack prepare pnpm@10.34.9 --activate >nul 2>nul
where pnpm >nul 2>nul
if errorlevel 1 goto no_pnpm
for /f "delims=" %%v in ('pnpm -v 2^>nul') do set "PNPM_VER=%%v"
echo   [环境] pnpm !PNPM_VER! 已就绪

rem ---------------------------- 3. 依赖 ----------------------------
:check_deps
if not exist "node_modules\vite\package.json" set "NEED_INSTALL=1"

rem ---------------------------- 4. 端口 ----------------------------
:check_port
netstat -ano 2>nul | findstr /C:":%PORT%" | findstr /C:"LISTENING" >nul 2>nul
if not errorlevel 1 set "PORT_BUSY=1"

rem ---------------------------- 汇总 ----------------------------
:summary
echo.
echo ============================================================
echo   执瓷管理后台 · 前端开发启动器
echo ============================================================
echo   目录       %CD%
echo   Node       !NODE_VER!
echo   pnpm       !PNPM_VER!
if "!NEED_INSTALL!"=="1" (
  echo   依赖       未安装，启动前会自动执行 pnpm install
) else (
  echo   依赖       已安装
)
if "!PORT_BUSY!"=="1" (
  echo   端口       %PORT% 已被占用，Vite 会自动顺延到下一个可用端口
) else (
  echo   端口       %PORT% 可用
)
echo   接口代理   /api/v1  →  http://127.0.0.1:8080  （需先启动后端）
echo ============================================================

if defined NODE_BAD (
  echo.
  echo   [警告] 当前 Node !NODE_VER! 不在项目要求范围内（engines 要求 22.x）。
  echo          继续启动可能遇到构建异常；建议切换 Node 22 后再试。
  echo          本机若同时装了多个 Node，请确认 PATH 中 22.x 排在前面。
  echo.
)

if "!CHECK_ONLY!"=="1" goto done_check

rem ---------------------------- 5. 安装依赖 ----------------------------
if "!NEED_INSTALL!"=="0" goto do_start

echo [1/2] 安装依赖（首次或依赖缺失，约 1-2 分钟）…
echo.
call pnpm install
if errorlevel 1 goto install_fail
echo.
echo [2/2] 启动开发服务器 …
goto do_start

rem ---------------------------- 6. 启动 ----------------------------
:do_start
echo.
echo   访问地址   http://127.0.0.1:%PORT%/
echo   停止服务   Ctrl+C
echo.
rem   注意：这里用 pnpm exec vite 而不是 pnpm run dev -- --port，
rem   pnpm 10 会把 -- 原样透传给 vite，导致 --port 失效（端口参数被吞）。
if "%OPEN%"=="1" (
  call pnpm exec vite --port %PORT% --open
) else (
  call pnpm exec vite --port %PORT%
)
echo.
echo [admin-web] 开发服务器已退出。
echo.
echo   按任意键关闭窗口。
pause >nul
exit /b 0

rem ---------------------------- 收尾 ----------------------------
:done_check
echo.
echo   [自检] 环境正常，可以启动。直接双击本文件即可。
echo.
exit /b 0

:install_fail
echo.
echo   [错误] pnpm install 失败，请检查网络或镜像源后重试。
echo          换源示例：pnpm config set registry https://registry.npmmirror.com
goto fail

:no_node
echo.
echo   [错误] 找不到 node 命令。
echo          请安装 Node 22 LTS，并确认 node 已在 PATH 中。
goto fail

:no_pnpm
echo.
echo   [错误] 无法自动启用 pnpm。
echo          请手动安装：npm i -g pnpm@10.34.9
echo          或执行：corepack enable pnpm
goto fail

:usage
echo.
echo 用法：start-dev.cmd [选项]
echo.
echo   --port ^<n^>    指定端口，默认 5173
echo   --no-open      启动但不自动打开浏览器
echo   --check        只做环境自检，不启动服务
echo   -h, --help     显示本帮助
echo.
echo 示例：
echo   start-dev.cmd
echo   start-dev.cmd --port 5180
echo.
goto fail

:fail
echo.
echo   启动未完成。按任意键关闭窗口。
pause >nul
exit /b 1
