#!/usr/bin/env python3
"""Interaction/UI regression tests on the Android emulator via uiautomator + touch injection.

Verifies (without relying on coordinates):
  - Listen mic button starts/stops the session (state + content-description change)
  - Talk PTT: holding one side activates ONLY that side; the other side is disabled
  - Dragging the finger off the hold button arms "release to cancel" and cancels without a result
  - Releasing with no speech (emulator mic is silent) returns to idle
  - Settings sheet, language picker (9 languages incl. Ozbekcha), text tab controls
Run: python3 tests/run_ui_tests.py [--apk dist/test/localinterp-0.5.0-x86_64.apk]
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ADB = os.environ.get("ADB") or os.path.join(os.environ.get("ANDROID_SDK_ROOT", os.path.expanduser("~/android-sdk")),
                                             "platform-tools", "adb")
SERIAL = os.environ.get("SERIAL", "emulator-5554")
PKG = "com.shixiuhai.localinterp"
PASS = 0
FAIL = 0


def adb(*args, timeout=30):
    return subprocess.run([ADB, "-s", SERIAL] + list(args), capture_output=True, text=True, timeout=timeout).stdout


def check(name, cond, detail=""):
    global PASS, FAIL
    if cond:
        PASS += 1
        print("PASS", name)
    else:
        FAIL += 1
        print("FAIL", name, "::", detail)


def dump():
    for _ in range(6):
        adb("shell", "rm", "-f", "/sdcard/ui.xml")
        out = adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        if "dumped" not in out:
            time.sleep(0.5)
            continue
        xml = adb("shell", "cat", "/sdcard/ui.xml")
        try:
            return ET.fromstring(xml)
        except Exception:
            time.sleep(0.4)
    return ET.Element("hierarchy")


def nodes(root):
    out = []
    for n in root.iter("node"):
        b = re.findall(r"-?\d+", n.attrib.get("bounds", ""))
        if len(b) != 4:
            continue
        x1, y1, x2, y2 = map(int, b)
        out.append({
            "text": n.attrib.get("text", ""),
            "desc": n.attrib.get("content-desc", ""),
            "enabled": n.attrib.get("enabled", "true") == "true",
            "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2, "bounds": (x1, y1, x2, y2),
        })
    return out


def find(root, desc=None, text=None, contains=None):
    for n in nodes(root):
        if desc is not None and n["desc"] != desc:
            continue
        if text is not None and n["text"] != text:
            continue
        if contains is not None and contains not in n["text"] and contains not in n["desc"]:
            continue
        return n
    return None


def wait_for(desc=None, text=None, contains=None, timeout=8.0):
    end = time.time() + timeout
    while time.time() < end:
        r = dump()
        n = find(r, desc=desc, text=text, contains=contains)
        if n:
            return n, r
        time.sleep(0.35)
    return None, dump()


def wait_gone(desc=None, contains=None, timeout=8.0):
    end = time.time() + timeout
    while time.time() < end:
        r = dump()
        if find(r, desc=desc, contains=contains) is None:
            return True, r
        time.sleep(0.35)
    return False, dump()


U_nodes = nodes


def tap(n):
    adb("shell", "input", "tap", str(n["cx"]), str(n["cy"]))


def main():
    apk = os.path.join(ROOT, "dist/test/localinterp-0.5.0-x86_64.apk")
    if "--apk" in sys.argv:
        apk = sys.argv[sys.argv.index("--apk") + 1]
    if os.path.isfile(apk):
        print("[ui-test] install", apk)
        adb("install", "-r", apk, timeout=300)
    adb("shell", "pm", "grant", PKG, "android.permission.RECORD_AUDIO")
    adb("shell", "cmd", "uimode", "night", "no")
    # Infinite ValueAnimator (listen pulse) keeps uiautomator from reaching idle; scale animations off.
    adb("shell", "settings", "put", "global", "animator_duration_scale", "0")
    adb("shell", "settings", "put", "global", "window_animation_scale", "0")
    adb("shell", "settings", "put", "global", "transition_animation_scale", "0")
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", PKG + "/.MainActivity")
    time.sleep(1.0)

    # --- Listen tab: round mic starts / stops ---
    mic, root = wait_for(desc="开始同传", timeout=15)
    check("listen starts idle", mic is not None)
    if mic:
        tap(mic)
        stop, root = wait_for(desc="停止同传", timeout=8)
        check("listen running shows stop", stop is not None)
        if stop:
            time.sleep(0.5)
            tap(stop)
            idle, root = wait_gone(desc="停止同传", timeout=8)
            back, root = wait_for(desc="开始同传", timeout=8)
            check("listen stops back to idle", idle and back is not None)

    # --- Talk tab: per-side hold, no cross-highlight ---
    tab, root = wait_for(desc="对话")
    check("talk tab present", tab is not None)
    if tab:
        tap(tab)
        up, root = wait_for(desc="按住说 English")
        low = find(root, desc="按住说 中文")
        check("talk idle has both hold buttons", up is not None and low is not None)
        if up and low:
            adb("shell", "input", "motionevent", "DOWN", str(up["cx"]), str(up["cy"]))
            time.sleep(0.6)
            r = dump()
            holding = find(r, desc="松开结束 · 正在听…")
            other = find(r, desc="按住说 中文")
            check("hold upper activates only upper", holding is not None and other is not None and other["enabled"] is False,
                  "holding=%s other=%s enabled=%s" % (holding is not None, other is not None,
                                                       other["enabled"] if other else None))
            # Slide the finger off the button -> release-to-cancel
            adb("shell", "input", "motionevent", "MOVE", "20", "20")
            time.sleep(0.5)
            r = dump()
            cancel = find(r, desc="松开取消")
            check("slide off arms cancel", cancel is not None)
            adb("shell", "input", "motionevent", "UP", "20", "20")
            time.sleep(0.7)
            r = dump()
            check("slide-cancel resets to idle",
                  find(r, desc="按住说 English") is not None and find(r, desc="按住说 中文") is not None
                  and find(r, desc="松开取消") is None and find(r, contains="正在识别") is None)
            # Press lower, release without speech -> returns to idle
            low2 = find(r, desc="按住说 中文")
            if low2:
                adb("shell", "input", "motionevent", "DOWN", str(low2["cx"]), str(low2["cy"]))
                time.sleep(0.5)
                r = dump()
                holding_low = find(r, desc="松开结束 · 正在听…")
                other_up = find(r, desc="按住说 English")
                check("hold lower activates only lower",
                      holding_low is not None and other_up is not None and other_up["enabled"] is False)
                adb("shell", "input", "motionevent", "UP", str(low2["cx"]), str(low2["cy"]))
                time.sleep(1.2)
                ok = False
                for _ in range(12):
                    r = dump()
                    if find(r, desc="按住说 中文") is not None and find(r, desc="按住说 English") is not None \
                            and find(r, contains="正在识别") is None and find(r, contains="松开结束") is None:
                        ok = True
                        break
                    time.sleep(0.4)
                check("silent release returns to idle", ok)

    # --- Settings sheet ---
    st, root = wait_for(desc="设置")
    if st:
        tap(st)
        time.sleep(0.6)
        r = dump()
        check("settings sheet opens", find(r, contains="语言 A") is not None and find(r, contains="语音播报") is not None)
        adb("shell", "input", "keyevent", "4")
        time.sleep(0.5)

    # --- Language picker: 9 languages incl. Ozbekcha ---
    pill, root = wait_for(desc="语言 A：中文")
    if pill:
        tap(pill)
        time.sleep(0.6)
        r = dump()
        texts = [n["text"] for n in nodes(r)] + [n["desc"] for n in nodes(r)]
        langs = ["中文", "English", "Oʻzbekcha", "Русский", "Українська", "日本語", "Español", "Français", "Deutsch"]
        missing = [l for l in langs if not any(l in t for t in texts)]
        check("language picker lists 9 languages", not missing, "missing=%s" % missing)
        adb("shell", "input", "keyevent", "4")
        time.sleep(0.5)

    # --- Text tab controls ---
    tt, root = wait_for(desc="文本")
    if tt:
        tap(tt)
        time.sleep(0.5)
        r = dump()
        check("text tab has translate/speak actions",
              find(r, desc="翻译并朗读") is not None and find(r, desc="仅朗读") is not None)

    # --- Top language pair switching is consistent everywhere ---
    lt, root = wait_for(desc="同传")
    if lt:
        tap(lt)
        pill, root = wait_for(desc="语言 A：中文")
        if pill:
            tap(pill)
            time.sleep(0.5)
            r = dump()
            eng = find(r, text="English")
            check("language picker has English row", eng is not None)
            if eng:
                tap(eng)  # English is currently language B -> swaps pair to English <-> 中文
                switched, root = wait_for(desc="语言 A：English", timeout=10)
                b_cn = find(root, desc="语言 B：中文")
                check("picker swap updates top pair", switched is not None and b_cn is not None)
                # Talk tab labels follow the new pair
                tab2, root2 = wait_for(desc="对话")
                if tab2:
                    tap(tab2)
                    up_cn, r2 = wait_for(desc="按住说 中文")
                    low_en = find(r2, desc="按住说 English")
                    check("talk buttons follow swapped pair", up_cn is not None and low_en is not None)
                    # Swap back with the top swap button
                    sw, r3 = wait_for(desc="交换语言")
                    if sw:
                        tap(sw)
                        back, r4 = wait_for(desc="语言 A：中文", timeout=10)
                        r5 = dump()
                        up_en = find(r5, desc="按住说 English")
                        low_cn = find(r5, desc="按住说 中文")
                        check("swap button restores pair and talk labels",
                              back is not None and up_en is not None and low_cn is not None)
        # Pick a non-English language (Ozbekcha) from the 9-language picker and confirm labels follow
        lt_uz, r = wait_for(desc="同传")
        if lt_uz:
            tap(lt_uz)
            pill_uz, r = wait_for(desc="语言 A：中文")
            if pill_uz:
                tap(pill_uz)
                time.sleep(0.5)
                r = dump()
                oz = None
                for n in U_nodes(r):
                    if "Oʻzbekcha" in n["text"] or "Oʻzbekcha" in n["desc"]:
                        oz = n
                        break
                check("language picker has Ozbekcha row", oz is not None)
                if oz:
                    tap(oz)
                    uz_ok, r = wait_for(desc="语言 A：Oʻzbekcha", timeout=45)
                    check("selecting Ozbekcha updates language A", uz_ok is not None)
                    if uz_ok:
                        tab_uz, r = wait_for(desc="对话", timeout=8)
                        if tab_uz:
                            tap(tab_uz)
                            r2 = dump()
                            check("talk labels reflect Ozbekcha pair",
                                  find(r2, desc="按住说 English") is not None
                                  and find(r2, desc="按住说 Oʻzbekcha") is not None)
                        # restore Chinese <-> English
                        lt2b, r = wait_for(desc="同传", timeout=8)
                        if lt2b:
                            tap(lt2b)
                        pill_restore, r = wait_for(desc="语言 A：Oʻzbekcha", timeout=8)
                        if pill_restore:
                            tap(pill_restore)
                            time.sleep(0.5)
                            r = dump()
                            cn = None
                            for n in U_nodes(r):
                                if n["text"] == "中文":
                                    cn = n
                                    break
                            if cn:
                                tap(cn)
                                restored, r = wait_for(desc="语言 A：中文", timeout=45)
                                check("restore Chinese language", restored is not None)

        # Switching pair while listen is running must stop the session cleanly
        lt2, r = wait_for(desc="同传")
        if lt2:
            tap(lt2)
            mic2, r = wait_for(desc="开始同传")
            if mic2:
                tap(mic2)
                st2, r = wait_for(desc="停止同传", timeout=8)
                sw2 = find(r, desc="交换语言")
                if st2 and sw2:
                    tap(sw2)
                    time.sleep(1.0)
                    r = dump()
                    idle_after = find(r, desc="开始同传") is not None
                    swapped = find(r, desc="语言 A：English") is not None
                    check("switching pair stops running listen", idle_after and swapped,
                          "idle=%s swapped=%s" % (idle_after, swapped))
                    sw3 = find(r, desc="交换语言")
                    if sw3:
                        tap(sw3)
                        wait_for(desc="语言 A：中文", timeout=8)

    # --- Debug WAV dialog: built-in demo makes the test always runnable ---
    st, root = wait_for(desc="设置")
    if st:
        tap(st)
        time.sleep(0.5)
        dbg, r = wait_for(contains="调试：WAV 文件测试")
        if dbg:
            tap(dbg)
            time.sleep(0.6)
            demo, r = wait_for(desc="内置示例中文", timeout=6)
            check("debug dialog offers built-in demo WAV", demo is not None)
            if demo:
                tap(demo)
                loaded, r = wait_for(contains="已载入内置示例", timeout=8)
                check("built-in demo loads a real path", loaded is not None)
                runb, r = wait_for(desc="运行文件测试", timeout=6)
                if runb:
                    tap(runb)
                    res, r = wait_for(contains="segments=1", timeout=60)
                    notfound = find(r, contains="找不到文件")
                    check("debug WAV test runs to completion", res is not None and notfound is None)
                adb("shell", "input", "keyevent", "4")
                time.sleep(0.4)

    print("SUMMARY pass=%d fail=%d" % (PASS, FAIL))
    sys.exit(1 if FAIL else 0)


if __name__ == "__main__":
    main()
