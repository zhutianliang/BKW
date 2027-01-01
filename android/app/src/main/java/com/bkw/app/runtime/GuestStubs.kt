package com.bkw.app.runtime

/**
 * 写进 guest /root/.bkw 的辅助文件：
 * GNOME Shell 启动时会探测 org.freedesktop.login1，而 proot 里没有 systemd/logind，
 * 所以起一条私有 system bus + 一个最小假 logind 让它过检查。
 */
object GuestStubs {

    const val SYSBUS_CONF = """<!DOCTYPE busconfig PUBLIC "-//freedesktop//DTD D-Bus Bus Configuration 1.0//EN"
 "http://www.freedesktop.org/standards/dbus/1.0/busconfig.dtd">
<busconfig>
  <type>system</type>
  <listen>unix:path=/tmp/bkw-sysbus</listen>
  <auth>EXTERNAL</auth>
  <policy context="default">
    <allow send_destination="*" eavesdrop="true"/>
    <allow eavesdrop="true"/>
    <allow own="*"/>
  </policy>
</busconfig>
"""

    const val PATCH_DING = """#!/usr/bin/env python3
# proot 里普通用户读不了 /proc/asound/*，DING 桌面图标扩展在这个读取上会抛异常，加个 try/catch。
p = '/usr/share/gnome-shell/extensions/ding@rastersoft.com/extension.js'
try:
    s = open(p).read()
except Exception:
    s = ''
old = "let [binaryData, etag] = processUser.load_bytes(null);"
new = "let binaryData, etag; try { [binaryData, etag] = processUser.load_bytes(null); } catch (e) { continue; }"
if old in s and new not in s:
    open(p, 'w').write(s.replace(old, new))
"""

    /**
     * 把 Ubuntu Dock 底部“九宫格”按钮的点击改成直接打开应用网格。
     * 原实现走 ShowAppsIcon.toggle()，内部有 shouldToggleByCornerOrButton() 判断，
     * 在 proot + 软件渲染下经常判定成"不该切换"，表现就是点了完全没反应（而 Super 键好使）。
     *
     * 另外 docking.js 的 _onShowAppsButtonToggled 里会写 Overview.ANIMATION_TIME，
     * 而 GNOME 46 里这个属性已经是只读的（模块导出常量），赋值会抛 TypeError 把整个流程炸掉，
     * 所以顺带把那两处赋值包成 try/catch。
     */
    const val PATCH_DOCK = """#!/usr/bin/env python3
import io
import sys

p = '/usr/share/gnome-shell/extensions/ubuntu-dock@ubuntu.com/dash.js'
try:
    s = io.open(p, encoding='utf-8').read()
except Exception:
    s = ''

if 'BKW_showApps' not in s:
    anchor = 'this._showAppsIcon.show(false);'
    body = '''
        // BKW_showApps: 九宫格直接打开应用网格，绕开 shouldToggleByCornerOrButton 的状态判断
        this._showAppsIcon.toggle = () => {
            if (Main.overview.visible)
                Main.overview.hide();
            else
                Main.overview.showApps();
        };'''
    if anchor in s:
        io.open(p, 'w', encoding='utf-8').write(s.replace(anchor, anchor + body, 1))

p2 = '/usr/share/gnome-shell/extensions/ubuntu-dock@ubuntu.com/docking.js'
try:
    d = io.open(p2, encoding='utf-8').read()
except Exception:
    d = ''

if d and 'try { Overview.ANIMATION_TIME' not in d:
    d = d.replace('Overview.ANIMATION_TIME = 1;',
                  'try { Overview.ANIMATION_TIME = 1; } catch (e) {}')
    d = d.replace('Overview.ANIMATION_TIME = oldAnimationTime;',
                  'try { Overview.ANIMATION_TIME = oldAnimationTime; } catch (e) {}')
    io.open(p2, 'w', encoding='utf-8').write(d)

p3 = '/usr/share/gnome-shell/extensions/ubuntu-dock@ubuntu.com/appIcons.js'
try:
    a = io.open(p3, encoding='utf-8').read()
except Exception:
    a = ''

if a and 'BKW_GIO_LAUNCH' not in a:
    old = '''                this.app.activate();
                this.animateLaunch();'''
    new = '''                // BKW_GIO_LAUNCH: proot 下 Shell.App.activate() 静默失败，直接用 Gio 启动
                let _bkw_launched = false;
                try {
                    const _info = Gio.DesktopAppInfo.new(this.app.id);
                    if (_info)
                        _bkw_launched = _info.launch([], null);
                } catch (e) {}
                if (!_bkw_launched)
                    this.app.activate();
                this.animateLaunch();'''
    if old in a:
        a = a.replace(old, new, 1)
        io.open(p3, 'w', encoding='utf-8').write(a)

# GJS 的 Gio.AppInfo.launch 不接受 null 作为 files，会抛 Expected type glist...
# 老版本补丁传的是 null，这里统一升级成空数组。
if a and '_info.launch(null, null)' in a:
    io.open(p3, 'w', encoding='utf-8').write(a.replace('_info.launch(null, null)', '_info.launch([], null)'))
"""

    const val FAKE_LOGIND = """#!/usr/bin/env python3
# Minimal fake org.freedesktop.login1 for running GNOME Shell inside proot (no systemd).
import os
import time
import dbus
import dbus.service
import dbus.mainloop.glib
from gi.repository import GLib

LOG = open('/tmp/fakelogind.log', 'a', buffering=1)


def log(*a):
    print(time.strftime('%H:%M:%S'), *a, file=LOG)


dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
bus = dbus.SystemBus()

ROOT = '/org/freedesktop/login1'
SESS = ROOT + '/session/auto'
USER = ROOT + '/user/self'
SEAT = ROOT + '/seat/seat0'

S = dbus.String
O = dbus.ObjectPath


class PropObj(dbus.service.Object):
    def __init__(self, path, iface, props):
        self.iface = iface
        self.props = props
        dbus.service.Object.__init__(self, bus, path)

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature='ss', out_signature='v')
    def Get(self, iface, prop):
        log('Get', self.iface, iface, prop)
        if prop in self.props:
            return self.props[prop]
        raise dbus.DBusException('No such property: %s' % prop,
                                 name='org.freedesktop.DBus.Error.InvalidArgs')

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature='s', out_signature='a{sv}')
    def GetAll(self, iface):
        log('GetAll', self.iface, iface)
        return dbus.Dictionary(self.props, signature='sv')

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature='ssv', out_signature='')
    def Set(self, iface, prop, value):
        log('Set', self.iface, iface, prop, value)

    @dbus.service.signal(dbus.PROPERTIES_IFACE, signature='sa{sv}as')
    def PropertiesChanged(self, iface, changed, invalid):
        pass


class Session(PropObj):
    def __init__(self):
        PropObj.__init__(self, SESS, 'org.freedesktop.login1.Session', {
            'Id': S('auto'),
            'User': dbus.Struct((dbus.UInt32(0), O(USER)), signature='uo'),
            'Name': S('root'),
            'Seat': dbus.Struct((O(SEAT), S('seat0')), signature='so'),
            'TTY': S(''),
            'Display': S(':153'),
            'Type': S('x11'),
            'Class': S('user'),
            'Desktop': S('ubuntu-xorg'),
            'Remote': dbus.Boolean(False),
            'Active': dbus.Boolean(True),
            'State': S('active'),
            'IdleHint': dbus.Boolean(False),
            'LockedHint': dbus.Boolean(False),
        })

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='', out_signature='')
    def Lock(self):
        log('Session.Lock')

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='', out_signature='')
    def Unlock(self):
        log('Session.Unlock')

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='', out_signature='')
    def Activate(self):
        log('Session.Activate')

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='', out_signature='')
    def Terminate(self):
        log('Session.Terminate')

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='b', out_signature='')
    def SetIdleHint(self, hint):
        log('Session.SetIdleHint', hint)

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='s', out_signature='')
    def SetType(self, t):
        log('Session.SetType', t)

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='s', out_signature='')
    def SetDisplay(self, d):
        log('Session.SetDisplay', d)

    @dbus.service.method('org.freedesktop.login1.Session', in_signature='b', out_signature='')
    def SetRemote(self, r):
        log('Session.SetRemote', r)


class User(PropObj):
    def __init__(self):
        PropObj.__init__(self, USER, 'org.freedesktop.login1.User', {
            'DisplayName': S('root'),
            'State': S('active'),
            'IdleHint': dbus.Boolean(False),
            'RuntimePath': S('/run/user/0'),
            'Service': S('bkw'),
            'GObjectPath': S(USER),
            'Sessions': dbus.Array([dbus.Struct((S('auto'), dbus.UInt32(0), S('root'), S('seat0'), O(SESS)), signature='susso')], signature='(susso)'),
        })


class Seat(PropObj):
    def __init__(self):
        PropObj.__init__(self, SEAT, 'org.freedesktop.login1.Seat', {
            'Id': S('seat0'),
            'ActiveSession': dbus.Struct((S('auto'), O(SESS)), signature='so'),
            'CanMultiSession': dbus.Boolean(False),
            'CanTTY': dbus.Boolean(False),
        })


class Manager(PropObj):
    def __init__(self):
        PropObj.__init__(self, ROOT, 'org.freedesktop.login1.Manager', {
            'CanPowerOff': S('no'),
            'CanReboot': S('no'),
            'CanSuspend': S('no'),
            'CanHibernate': S('no'),
            'CanHybridSleep': S('no'),
            'PreparingForShutdown': dbus.Boolean(False),
            'PreparingForSleep': dbus.Boolean(False),
            'Docked': dbus.Boolean(False),
            'RebootToFirmwareSetup': dbus.Boolean(False),
            'RebootToBootLoaderEntry': dbus.Boolean(False),
            'RebootToBootLoaderMenu': dbus.Boolean(False),
        })

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='s', out_signature='o')
    def GetSession(self, sid):
        log('Manager.GetSession', sid)
        return O(SESS)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='u', out_signature='o')
    def GetSessionByPID(self, pid):
        log('Manager.GetSessionByPID', pid)
        return O(SESS)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='u', out_signature='o')
    def GetSessionByUID(self, uid):
        log('Manager.GetSessionByUID', uid)
        return O(SESS)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='a(susso)')
    def ListSessions(self):
        log('Manager.ListSessions')
        return dbus.Array([dbus.Struct((S('auto'), dbus.UInt32(0), S('root'), S('seat0'), O(SESS)), signature='susso')], signature='(susso)')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='s', out_signature='o')
    def GetSeat(self, sid):
        log('Manager.GetSeat', sid)
        return O(SEAT)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='u', out_signature='o')
    def GetUser(self, uid):
        log('Manager.GetUser', uid)
        return O(USER)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='ao')
    def ListSeats(self):
        return dbus.Array([O(SEAT)], signature='o')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='ao')
    def ListUsers(self):
        return dbus.Array([O(USER)], signature='o')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='s')
    def CanSuspend(self):
        return S('no')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='s')
    def CanHibernate(self):
        return S('no')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='s')
    def CanHybridSleep(self):
        return S('no')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='s')
    def CanPowerOff(self):
        return S('yes')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='s')
    def CanReboot(self):
        return S('yes')

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def Suspend(self, flag):
        log('Manager.Suspend', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def Hibernate(self, flag):
        log('Manager.Hibernate', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def HybridSleep(self, flag):
        log('Manager.HybridSleep', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def PowerOff(self, flag):
        log('Manager.PowerOff', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def Reboot(self, flag):
        log('Manager.Reboot', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='b', out_signature='')
    def SetRebootToFirmwareSetup(self, flag):
        log('Manager.SetRebootToFirmwareSetup', flag)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='ssss', out_signature='h')
    def Inhibit(self, what, who, why, mode):
        log('Manager.Inhibit', what, who, why, mode)
        fd = os.open('/dev/null', os.O_RDONLY)
        return dbus.types.UnixFd(fd)

    @dbus.service.method('org.freedesktop.login1.Manager', in_signature='', out_signature='a(susssuu)')
    def ListInhibitors(self):
        return dbus.Array([], signature='(susssuu)')


sid = dbus.service.BusName('org.freedesktop.login1', bus=bus)
mgr = Manager()
sess = Session()
usr = User()
seat = Seat()
log('fake-logind ready on', os.environ.get('DBUS_SYSTEM_BUS_ADDRESS', '(default)'))
GLib.MainLoop().run()
"""
}
