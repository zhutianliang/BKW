package com.bkw.app.runtime

import com.bkw.app.data.Desktop
import com.bkw.app.data.Instance
import java.io.File

/** 组装 proot 启动命令与环境变量，并写入 guest 内的桌面启动脚本。 */
object ProotCommand {

    // 使用 Termux 维护的 proot 分支：
    // --link2symlink：Android SELinux 禁止应用目录内创建硬链接，用它把 link() 模拟为符号链接；
    // --kill-on-exit：proot 主进程退出时清掉 Xvnc/桌面等残留子进程。
    // 身份保持假 root：apt 安装包要 euid==0，换成普通 uid 等于把"能装 Linux 应用"废掉。
    // Android 没有 /dev/shm，Chromium(Electron) 与 WebKit 都靠它做共享内存，
    // 直接把应用私有目录绑到 /dev/shm，微信/QQ/浏览器才不会 FATAL 自杀。
    fun buildArgs(
        prootBin: File,
        paths: InstancePaths,
        shmDir: File,
        instance: Instance,
    ): List<String> {
        shmDir.mkdirs()
        shmDir.setReadable(true, false)
        shmDir.setWritable(true, false)
        shmDir.setExecutable(true, false)

        val args = mutableListOf(
            prootBin.absolutePath,
            "--link2symlink",
            "--kill-on-exit",
            "-0",
            "-r", paths.rootfs.absolutePath,
            "-b", "/dev",
            "-b", "${shmDir.absolutePath}:/dev/shm",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/sdcard",
        )

        // 共享的 Android 目录挂到 guest 的 /root/Android/<名字>，桌面里一眼能找到。
        // 源目录不存在时跳过，否则 proot 会直接起不来。
        val androidRoot = android.os.Environment.getExternalStorageDirectory()
        args += sharedBinds(paths, instance, androidRoot)

        args += listOf(
            "-w", "/root",
            "/usr/bin/env",
            "HOME=/root",
            "USER=root",
            "TERM=xterm-256color",
            "LANG=zh_CN.UTF-8",
            "TMPDIR=/tmp",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "SHELL=/bin/sh",
            "/bin/sh",
            "/root/.bkw/start-desktop.sh",
        )
        return args
    }

    private fun sharedBinds(
        paths: InstancePaths,
        instance: Instance,
        androidRoot: File,
    ): List<String> {
        val binds = mutableListOf<String>()
        for (dir in instance.sharedDirs) {
            val src = File(androidRoot, dir)
            if (!src.isDirectory) continue
            binds += "-b"
            binds += "${src.absolutePath}:/root/Android/$dir"
        }
        if (binds.isNotEmpty()) {
            // proot 需要挂载点父目录在 rootfs 里真实存在
            File(paths.rootfs, "root/Android").mkdirs()
        }
        return binds
    }

    /** proot 进程本身需要的宿主环境；guest 内的环境由 /usr/bin/env 指定。 */
    fun hostEnvironment(paths: InstancePaths, tmpDir: File, prootDir: File): Map<String, String> = mapOf(
        "PATH" to "/system/bin:/system/xbin:/vendor/bin",
        "HOME" to paths.base.absolutePath,
        "TMPDIR" to tmpDir.absolutePath,
        "PROOT_TMP_DIR" to tmpDir.absolutePath,
        "PROOT_NO_SECCOMP" to "1",
        "PROOT_LOADER" to File(prootDir, "loader").absolutePath,
        "LD_LIBRARY_PATH" to prootDir.absolutePath,
        "LANG" to "C.UTF-8",
    )

    /** 写入 rootfs/root/.bkw/start-desktop.sh：先起 Xvnc（仅监听本机），再拉起发行版官方桌面。 */
    fun writeStartScript(paths: InstancePaths, instance: Instance, port: Int, geometry: String) {
        // 确保挂载点目录存在（某些最小 rootfs 的 /dev /proc /sys 为空或被裁掉）
        for (d in listOf("dev", "proc", "sys", "tmp", "root", "root/.bkw", "sdcard")) {
            File(paths.rootfs, d).mkdirs()
        }

        val dir = File(paths.rootfs, "root/.bkw")
        // 显示号跟端口一一对应：X 的 abstract socket 名称是全局的，
        // 多实例都用 :1 会撞成 "server already running"。
        val display = port - 5900

        val script = buildString {
            appendLine("#!/bin/sh")
            appendLine("export HOME=/root")
            appendLine("export USER=root")
            appendLine("export LANG=zh_CN.UTF-8")
            appendLine("export LANGUAGE=zh_CN:zh")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
            // 不再设置 ulimit -v：RLIMIT_AS 会被所有后代进程继承，而 Chromium/Electron 应用启动时会预留
            // 很大的虚拟地址空间（实测 QQ 主进程 VmPeak ≈ 240GB、微信 ≈ 120GB），之前按内存算出的
            // 24GB 上限会让微信/QQ 在 exec 后立刻退出，表现为 Dock 点击无反应。
            // 虚拟地址空间本身不占真实内存，真实内存压力交给 Android 的 LMK 管理。
            // CPU 核心分配：优先绑大核（A7x 大核吞吐高，小核留给 Android UI 和 VNC 客户端），
            // 并把 llvmpipe 的线程数对齐到实际绑定的核数，避免默认 nproc=8 的线程超额打架。
            appendLine("SEL=\"0-${instance.cores - 1}\"")
            appendLine("MAXF=0")
            appendLine("for d in /sys/devices/system/cpu/cpu[0-9]*; do v=\$(cat \"\$d/cpufreq/cpuinfo_max_freq\" 2>/dev/null); [ -n \"\$v\" ] && [ \"\$v\" -gt \"\$MAXF\" ] && MAXF=\$v; done")
            appendLine("if [ \"\$MAXF\" -gt 0 ]; then")
            appendLine("  BIG=\"\"")
            appendLine("  for d in /sys/devices/system/cpu/cpu[0-9]*; do")
            appendLine("    v=\$(cat \"\$d/cpufreq/cpuinfo_max_freq\" 2>/dev/null) || continue")
            appendLine("    [ -n \"\$v\" ] || continue")
            appendLine("    [ \"\$v\" -ge \$((MAXF * 85 / 100)) ] || continue")
            appendLine("    c=\${d#/sys/devices/system/cpu/cpu}")
            appendLine("    BIG=\"\$BIG \$c\"")
            appendLine("  done")
            appendLine("  SEL=\$(echo \$BIG | tr ' ' '\\n' | head -n ${instance.cores} | tr '\\n' ',' | sed 's/,\$//')")
            appendLine("  [ -n \"\$SEL\" ] || SEL=\"0-${instance.cores - 1}\"")
            appendLine("fi")
            appendLine("if command -v taskset >/dev/null 2>&1; then taskset -cp \$SEL \$\$ >/dev/null 2>&1 || true; fi")
            appendLine("export LP_NUM_THREADS=\$(echo \"\$SEL\" | tr ',' '\\n' | wc -l | tr -d ' ')")
            appendLine("export DISPLAY=:$display")
            appendLine("export XDG_RUNTIME_DIR=/tmp/runtime-root")
            appendLine("export XDG_SESSION_TYPE=x11")
            appendLine("export GDK_BACKEND=x11")
            appendLine("export QT_QPA_PLATFORM=xcb")
            // VLC 在 proot 下按默认路径找不到自己的插件目录，只会加载 core 然后静默退出（退出码 1）。
            // 显式指定插件目录，Dock、终端等所有子进程都会继承。
            appendLine("export VLC_PLUGIN_PATH=/usr/lib/aarch64-linux-gnu/vlc/plugins")
            appendLine("mkdir -p \"\$XDG_RUNTIME_DIR\" /tmp/.X11-unix")
            appendLine("chmod 700 \"\$XDG_RUNTIME_DIR\" 2>/dev/null || true")
            appendLine("chmod 1777 /tmp /tmp/.X11-unix 2>/dev/null || true")
            appendLine("rm -f /tmp/.X$display-lock /tmp/.X11-unix/X$display")
            appendLine("LOG=/root/.bkw/session.log")
            // -dpi 96 + 24 位色，软件渲染（无 GPU 直通，桌面用 llvmpipe）
            appendLine("Xvnc :$display -geometry $geometry -depth 24 -rfbport $port -localhost -SecurityTypes None -AlwaysShared -dpi 96 2>&1 | tee /tmp/xvnc.log &")
            appendLine("i=0; while [ ! -e /tmp/.X11-unix/X$display ] && [ \"\$i\" -lt 50 ]; do sleep 0.2; i=\$((i+1)); done")
            appendLine("export LIBGL_ALWAYS_SOFTWARE=1")
            appendLine("export GALLIUM_DRIVER=llvmpipe")
            // 软件渲染省 CPU：关无障碍总线、GTK4/Qt 走软件路径而不是 GL 合成
            appendLine("export NO_AT_BRIDGE=1")
            appendLine("export GSK_RENDERER=cairo")
            appendLine("export QT_QUICK_BACKEND=software")
            appendLine("if command -v dbus-launch >/dev/null 2>&1; then eval \"\$(dbus-launch --sh-syntax)\"; fi")
            // 软件渲染下省 CPU：关动画、停掉 torrent 式的 tracker 文件索引
            appendLine("gsettings set org.gnome.desktop.interface enable-animations false 2>/dev/null || true")
            appendLine("gsettings set org.gnome.desktop.interface gtk-enable-animations false 2>/dev/null || true")
            appendLine("gsettings set org.gnome.shell.extensions.dash-to-dock animate-show-apps false 2>/dev/null || true")
            // 把镜像里预装的应用固定到 Ubuntu Dock，进桌面直接能看到
            appendLine("gsettings set org.gnome.shell favorite-apps \"['wechat.desktop', 'qq.desktop', 'wps-office-wps.desktop', 'org.gnome.Epiphany.desktop', 'vlc.desktop', 'org.gnome.Nautilus.desktop', 'org.gnome.Terminal.desktop']\" 2>/dev/null || true")
            appendLine("rm -f /etc/xdg/autostart/tracker-miner-fs-3.desktop")
            // ---- 预装应用兜底 ----
            // 镜像里的 desktop 文件是软件源原版，下面几个在 proot 环境里会直接拒绝启动：
            //   微信  缺 libatomic.so.1（镜像瘦身裁掉了 libatomic1）→ 随 APK 带 deb，启动时解包复制；
            //   QQ    Electron 以 root 运行要求 --no-sandbox；
            //   浏览器 WebKit 的 bwrap 沙箱读不到 /proc/sys/kernel/overflowuid → 关沙箱 + 关合成；
            //   VLC   检测到 euid==0 直接退出 → 用预加载 shim 假装普通用户。
            appendLine("mkdir -p /dev/shm /usr/local/lib/bkw /tmp/appfix")
            appendLine("chmod 1777 /dev/shm 2>/dev/null || true")
            // 微信缺 libatomic.so.1。不走 dpkg -i（proot 里 dpkg 数据库/依赖检查容易失败），
            // 直接解包把库文件复制到系统库目录和 /opt/wechat（微信带 $ORIGIN 搜索路径）。
            appendLine("if [ -f /tmp/appfix/libatomic1.deb ] && [ ! -e /usr/lib/aarch64-linux-gnu/libatomic.so.1 ]; then")
            appendLine("  mkdir -p /tmp/appfix/atl")
            appendLine("  dpkg-deb -x /tmp/appfix/libatomic1.deb /tmp/appfix/atl >/dev/null 2>&1 || true")
            appendLine("  ATO=/tmp/appfix/atl/usr/lib/aarch64-linux-gnu/libatomic.so.1.2.0")
            appendLine("  if [ -f \"\$ATO\" ]; then")
            appendLine("    cp -f \"\$ATO\" /usr/lib/aarch64-linux-gnu/ 2>/dev/null || true")
            appendLine("    ln -sf libatomic.so.1.2.0 /usr/lib/aarch64-linux-gnu/libatomic.so.1 2>/dev/null || true")
            appendLine("    cp -f \"\$ATO\" /opt/wechat/ 2>/dev/null || true")
            appendLine("    ldconfig 2>/dev/null || true")
            appendLine("  fi")
            appendLine("fi")
            appendLine("if [ -f /tmp/appfix/libbkw-nonroot.so ]; then cp -f /tmp/appfix/libbkw-nonroot.so /usr/local/lib/bkw/libbkw-nonroot.so; chmod 755 /usr/local/lib/bkw/libbkw-nonroot.so; fi")
            appendLine("if [ -f /usr/share/applications/qq.desktop ] && ! grep -q -- '--no-sandbox' /usr/share/applications/qq.desktop; then sed -i 's|^Exec=/opt/QQ/qq|Exec=/opt/QQ/qq --no-sandbox|' /usr/share/applications/qq.desktop; fi")
            appendLine("if [ -f /usr/share/applications/org.gnome.Epiphany.desktop ] && ! grep -q WEBKIT_DISABLE_SANDBOX /usr/share/applications/org.gnome.Epiphany.desktop; then sed -i 's|^Exec=epiphany|Exec=env WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS=1 WEBKIT_DISABLE_COMPOSITING_MODE=1 WEBKIT_DISABLE_DMABUF_RENDERER=1 epiphany|' /usr/share/applications/org.gnome.Epiphany.desktop; fi")
            appendLine("if [ -f /usr/share/applications/vlc.desktop ] && ! grep -q libbkw-nonroot /usr/share/applications/vlc.desktop; then sed -i 's|^Exec=/usr/bin/vlc --started-from-file|Exec=env LD_PRELOAD=/usr/local/lib/bkw/libbkw-nonroot.so /usr/bin/vlc --started-from-file|' /usr/share/applications/vlc.desktop; fi")
            appendLine("if [ -f /usr/share/applications/vlc.desktop ] && grep -q '^Exec=env ' /usr/share/applications/vlc.desktop && ! grep -q VLC_PLUGIN_PATH /usr/share/applications/vlc.desktop; then sed -i 's|^Exec=env |Exec=env VLC_PLUGIN_PATH=/usr/lib/aarch64-linux-gnu/vlc/plugins |' /usr/share/applications/vlc.desktop; fi")
            // guest 里默认没有 resolv.conf；手机开着"私有 DNS(DoT)"时系统会拦掉明文 53，关掉后这里即可生效。
            appendLine("if [ ! -s /etc/resolv.conf ] || ! grep -q nameserver /etc/resolv.conf 2>/dev/null; then printf 'nameserver 223.5.5.5\\nnameserver 119.29.29.29\\n' > /etc/resolv.conf; fi")
            when (instance.desktop) {
                // Ubuntu 官方桌面（GNOME on Xorg）
                Desktop.GNOME -> {
                    // proot 里没有 systemd/logind，起一条私有 system bus + 假 logind，
                    // 否则 gnome-shell 会在 LoginManagerSystemd 处抛异常直接退出。
                    appendLine("mkdir -p /run/dbus /var/run/dbus")
                    appendLine("rm -f /tmp/bkw-sysbus /tmp/fakelogind.log")
                    appendLine("dbus-daemon --config-file=/root/.bkw/sysbus.conf --fork --print-address=1 > /tmp/sysbus.addr 2>/tmp/sysbus.err || tee -a \$LOG < /tmp/sysbus.err")
                    appendLine("export DBUS_SYSTEM_BUS_ADDRESS=unix:path=/tmp/bkw-sysbus")
                    appendLine("python3 /root/.bkw/fake-logind.py >/tmp/fakelogind.out 2>&1 &")
                    appendLine("sleep 2")
                    appendLine("export XDG_CURRENT_DESKTOP=ubuntu:GNOME")
                    appendLine("export XDG_SESSION_DESKTOP=ubuntu")
                    appendLine("export DESKTOP_SESSION=ubuntu")
                    appendLine("export GNOME_SHELL_SESSION_MODE=ubuntu")
                    // gsd-rfkill 在 proot 里没有 /dev/rfkill 会崩溃重启，拖垮整个会话，
                    // 把它从 RequiredComponents 和自启动里摘掉。
                    appendLine("sed -i 's/org.gnome.SettingsDaemon.Rfkill;//g' /usr/share/gnome-session/sessions/ubuntu.session 2>/dev/null || true")
                    appendLine("rm -f /etc/xdg/autostart/org.gnome.SettingsDaemon.Rfkill.desktop")
                    appendLine("python3 /root/.bkw/patch-ding.py 2>/dev/null || true")
                    appendLine("python3 /root/.bkw/patch-dock.py 2>/dev/null || true")
                    appendLine("if command -v gnome-session >/dev/null 2>&1; then")
                    appendLine("  gnome-session --session=ubuntu 2>&1 | tee -a \$LOG")
                    appendLine("fi")
                    appendLine("startxfce4 2>&1 | tee -a \$LOG")
                }
                // Kali 官方桌面（XFCE）
                Desktop.XFCE -> {
                    appendLine("export XDG_CURRENT_DESKTOP=XFCE")
                    appendLine("startxfce4 2>&1 | tee -a \$LOG")
                }
            }
        }

        File(dir, "start-desktop.sh").apply {
            writeText(script)
            setExecutable(true, false)
        }
        if (instance.desktop == Desktop.GNOME) {
            File(dir, "sysbus.conf").writeText(GuestStubs.SYSBUS_CONF)
            File(dir, "fake-logind.py").writeText(GuestStubs.FAKE_LOGIND)
            File(dir, "patch-ding.py").writeText(GuestStubs.PATCH_DING)
            File(dir, "patch-dock.py").writeText(GuestStubs.PATCH_DOCK)
        }
    }
}
