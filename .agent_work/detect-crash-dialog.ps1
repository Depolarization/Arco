# 无头检测 AWT/Compose 错误对话框（标题 Error / 类 SunAwtDialog）与目标进程的顶层窗口
# 用法：powershell -NoProfile -File <本文件>
param([string]$ExeName = "java.exe")

Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public class WinEnum {
    public delegate bool EnumProc(IntPtr hWnd, IntPtr lParam);
    [DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc cb, IntPtr p);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowTextW(IntPtr hWnd, StringBuilder s, int n);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetClassNameW(IntPtr hWnd, StringBuilder s, int n);
    public static List<string> Dump() {
        var res = new List<string>();
        EnumWindows(delegate(IntPtr h, IntPtr p) {
            uint pid; GetWindowThreadProcessId(h, out pid);
            var t = new StringBuilder(512); GetWindowTextW(h, t, 512);
            var c = new StringBuilder(512); GetClassNameW(h, c, 512);
            if (t.Length > 0 || c.ToString() == "SunAwtDialog") {
                res.Add(pid + "|" + c.ToString() + "|" + t.ToString());
            }
            return true;
        }, IntPtr.Zero);
        return res;
    }
}
"@

$targets = @()
foreach ($line in [WinEnum]::Dump()) {
    $parts = $line.Split('|')
    $wpid = [int]$parts[0]; $cls = $parts[1]; $title = $parts[2]
    try { $name = (Get-Process -Id $wpid -ErrorAction Stop).ProcessName } catch { continue }
    if ($name -like $ExeName) { $targets += ("{0,-12} class={1,-16} title={2}" -f $name, $cls, $title) }
}
if ($targets.Count -eq 0) {
    Write-Output "NO_WINDOW_FOR_$ExeName"
} else {
    foreach ($t in $targets) { Write-Output $t }
}
$err = $targets | Where-Object { $_ -match "SunAwtDialog|Error" }
if ($err) { Write-Output "CRASH_DIALOG_DETECTED" } else { Write-Output "NO_CRASH_DIALOG" }
