#!/usr/bin/env bash
# Emulator smoke test, run inside reactivecircus/android-emulator-runner.
# The action executes each line of its `script:` input separately, so all the
# multi-line logic lives here and the workflow calls this file as one command.
#
# It expects dist/*.apk and tools/emulator_tap.py in the working directory.
set -uxo pipefail

mkdir -p screens
adb wait-for-device

# Headless emulators can show their own launcher ANR dialog; suppress system
# error dialogs so screenshots show the app under test. We still capture app
# logcat below.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

# Headless Pixel Launcher sometimes throws its own ANR dialog on top of the app.
# hide_error_dialogs does not always suppress it; dismiss it wherever it shows up.
dismiss_anr() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 0
  adb pull /sdcard/ui.xml /tmp/ui-anr.xml >/dev/null 2>&1 || return 0
  if grep -qE "isn't responding|is not responding|not responding" /tmp/ui-anr.xml; then
    local wait_coords
    wait_coords="$(python3 tools/emulator_tap.py /tmp/ui-anr.xml "Wait" any 2>/dev/null || true)"
    if [ -n "${wait_coords}" ]; then
      echo "Dismissing system ANR dialog"
      adb shell input tap ${wait_coords}
      sleep 1
    fi
  fi
}

# CI now publishes per-ABI APKs plus a universal one. The emulator is x86_64.
APK="$(ls dist/*x86_64*.apk 2>/dev/null | head -n1 || true)"
if [ -z "${APK}" ]; then
  APK="$(ls dist/*universal*.apk 2>/dev/null | head -n1 || true)"
fi
if [ -z "${APK}" ]; then
  echo "no x86_64/universal APK in dist/" >&2
  exit 1
fi
echo "Installing ${APK}"
adb install -r "${APK}"
adb shell pm grant dev.dariondong.sstvpoem android.permission.RECORD_AUDIO
adb shell pm grant dev.dariondong.sstvpoem android.permission.POST_NOTIFICATIONS
# QA for open-with: the target app has the optional audio media read grant so it
# can read the MediaStore MP3 URI without a sender-side URI grant (adb shell has
# no permission to issue the grant itself).
adb shell pm grant dev.dariondong.sstvpoem android.permission.READ_MEDIA_AUDIO || true
# Let the in-app updater hand the verified APK straight to the package installer.
# (The app still checks canRequestPackageInstalls(); QA pre-grants it via appops.)
adb shell appops set dev.dariondong.sstvpoem REQUEST_INSTALL_PACKAGES allow || true
adb shell am start -W -n dev.dariondong.sstvpoem/.MainActivity
sleep 4
dismiss_anr
# The launcher dialog can steal focus; bring the app back and dismiss again.
adb shell am start -W -n dev.dariondong.sstvpoem/.MainActivity >/dev/null 2>&1 || true
sleep 2
dismiss_anr
sleep 1

capture_ui() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 \
    && adb pull /sdcard/ui.xml "$1" >/dev/null 2>&1 || true
}

tap_by_text() {
  dismiss_anr
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml /tmp/ui-tap.xml >/dev/null 2>&1 || return 1
  local coords
  coords="$(python3 tools/emulator_tap.py /tmp/ui-tap.xml "$1" "${2:-any}" 2>/dev/null)" || return 1
  adb shell input tap $coords
}

shot() {
  adb exec-out screencap -p > "screens/$1"
}

adb shell wm size > screens/wm-size.txt
shot 01-receive-idle.png
capture_ui screens/ui-receive.xml

# Scroll the receive page to reach the demo link and epigraph.
adb shell input swipe 540 1800 540 1000 400
sleep 1
shot 02-receive-scrolled.png
capture_ui screens/ui-receive-scrolled.xml
if tap_by_text "播放演示信号"; then
  sleep 2
  # Back to the top so the live plate is captured with the page title.
  adb shell input swipe 540 800 540 2000 300
  adb shell input swipe 540 800 540 2000 300
  sleep 1
  shot 03-receive-demo-listening.png
  sleep 5
  shot 04-receive-demo-image.png
  # The save button lives in the fixed bar at the bottom right. Tap it by
  # coordinates instead of running UIAutomator while the image is actively
  # decoding (dumps can stall during live frames). The screenshot above shows
  # the bar; this saves the mid-image snapshot without interrupting reception.
  adb shell input tap 914 2138
  sleep 2
  shot 04b-receive-mid-saved.png
  sleep 14
  shot 05-receive-demo-complete.png
  capture_ui screens/ui-receive-complete.xml
  # Auto-save is off by default: save manually from the sticky bar, then verify
  # the archive gets the image.
  if tap_by_text "保存图像"; then
    sleep 2
    shot 05b-receive-saved.png
  else
    echo "manual save button not found"
  fi
else
  echo "demo button not found by text; see ui-receive-scrolled.xml"
fi

# 03 Archive tab, open the first contact-sheet tile if one exists.
adb shell input tap 675 2280
sleep 3
shot 06-archive.png
capture_ui screens/ui-archive.xml
if tap_by_text "点按查看"; then
  sleep 3
  shot 07-archive-detail.png
  capture_ui screens/ui-archive-detail.xml
  # Scroll to the action row and exercise the text editor; save as a new item.
  adb shell input swipe 540 1900 540 700 300
  sleep 1
  adb shell input swipe 540 1900 540 700 300
  sleep 1
  editor_opened=0
  editor_saved=0
  if tap_by_text "编辑图像"; then
    editor_opened=1
    sleep 2
    shot 07b-editor.png
    capture_ui screens/ui-editor.xml
    # Standard canvas: inline text input (no modal sheet), then drag the
    # selected object with its handles.
    if tap_by_text "文字"; then
      sleep 2
      shot 07b1-editor-text-input.png
      capture_ui screens/ui-editor-text-input.xml
      if tap_by_text "输入文字"; then
        sleep 1
      fi
      adb shell input text "73"
      sleep 1
      if tap_by_text "完成"; then
        sleep 2
      else
        echo "inline text done button not found"
      fi
      shot 07c-editor-text.png
      capture_ui screens/ui-editor-text.xml
      # Selected element has a bounding box and corner handles; drag the
      # bottom-right handle to scale the text, then move the element.
      adb shell input swipe 608 1098 700 1190 500
      sleep 1
      shot 07c1-editor-scale.png
      capture_ui screens/ui-editor-scale.xml
      adb shell input swipe 540 1100 380 980 600
      sleep 1
      shot 07c2-editor-moved.png
      capture_ui screens/ui-editor-moved.xml
      # Drag the circular rotate handle above the selected text ~45° clockwise.
      adb shell input swipe 386 642 587 725 600
      sleep 2
      shot 07c2b-editor-text-rotated.png
      capture_ui screens/ui-editor-text-rotated.xml
      # Zoom the base image with the explicit zoom control.
      if tap_by_text "+"; then
        sleep 1
        shot 07c3-editor-zoom.png
        capture_ui screens/ui-editor-zoom.xml
      fi
      if tap_by_text "适应"; then
        sleep 1
      fi
      # Draw an arrow and a brush stroke.
      if tap_by_text "箭头"; then
        sleep 1
        adb shell input swipe 250 1200 750 1120 500
        sleep 2
        shot 07c4-editor-arrow.png
        capture_ui screens/ui-editor-arrow.xml
      else
        echo "editor arrow tool not found"
      fi
      if tap_by_text "涂鸦"; then
        sleep 1
        adb shell input swipe 280 1400 760 1300 600
        sleep 2
        shot 07c5-editor-brush.png
        capture_ui screens/ui-editor-brush.xml
      else
        echo "editor brush tool not found"
      fi
      # Undo and redo the last stroke.
      if tap_by_text "撤销"; then
        sleep 1
        shot 07c6-editor-undo.png
        capture_ui screens/ui-editor-undo.xml
      fi
      if tap_by_text "重做"; then
        sleep 1
      fi
      # Eraser: tap the arrow to remove it; then return to selection.
      if tap_by_text "橡皮"; then
        sleep 1
        adb shell input tap 500 1160
        sleep 1
        shot 07c7-editor-erased.png
        capture_ui screens/ui-editor-erased.xml
      else
        echo "editor eraser tool not found"
      fi
      if tap_by_text "选择"; then
        sleep 1
      fi
      # Rotate 90 degrees clockwise. Annotations flatten into the new base and
      # Undo would restore them; the apply button must stay enabled.
      if tap_by_text "旋转"; then
        sleep 1
        shot 07c8-editor-rotate-sheet.png
        capture_ui screens/ui-editor-rotate-sheet.xml
        if tap_by_text "向右旋转 90°"; then
          sleep 2
          shot 07c9-editor-rotated.png
          capture_ui screens/ui-editor-rotated.xml
        else
          echo "rotate action not found"
        fi
      else
        echo "editor rotate tool not found"
      fi
      # Free crop: choose 1:1, capture the dimmed crop editor, then apply.
      if tap_by_text "裁剪"; then
        sleep 2
        shot 07d0-editor-crop.png
        capture_ui screens/ui-editor-crop.xml
        if tap_by_text "1:1"; then
          sleep 1
          shot 07d1-editor-crop-square.png
          capture_ui screens/ui-editor-crop-square.xml
        else
          echo "crop aspect control not found"
        fi
        if tap_by_text "应用裁剪"; then
          sleep 3
          shot 07d2-editor-cropped.png
          capture_ui screens/ui-editor-cropped.xml
        else
          echo "crop apply action not found"
        fi
      else
        echo "editor crop tool not found"
      fi
      if tap_by_text "存为新档案"; then
        editor_saved=1
        sleep 3
        shot 07d-editor-saved.png
        capture_ui screens/ui-editor-saved.xml
      else
        echo "editor apply button not found"
      fi
    else
      echo "editor text tool not found"
    fi
  else
    echo "editor entry not found"
  fi
  if [ "${editor_opened}" = "1" ] && [ "${editor_saved}" = "0" ]; then
    # Still inside the editor: cancel it before leaving the detail page.
    adb shell input keyevent 4
    sleep 1
  fi
  # From the (new or original) detail page, return once to the archive list.
  adb shell input keyevent 4
  sleep 2
else
  echo "archive tile not found by content-desc"
fi

# Archive → 录音: first full-speed decode (new in 0.2.1), then the 2× replay.
if tap_by_text "录音"; then
  sleep 2
  shot 06b-recordings.png
  capture_ui screens/ui-recordings.xml
  # Export the recording WAV into Download/SSTVpoem, then decode a range.
  if tap_by_text "导出"; then
    sleep 4
    shot 06b1-recording-exported.png
    capture_ui screens/ui-recording-exported.xml
    adb shell ls -l /sdcard/Download/SSTVpoem > screens/recording-export-dir.txt 2>&1 || true
  else
    echo "recording export action not found"
  fi
  # Recording share: FileProvider must accept files/recordings/*.wav.
  if tap_by_text "分享"; then
    sleep 2
    shot 06b1b-recording-share.png
    capture_ui screens/ui-recording-share.xml
    adb shell input keyevent 4
    sleep 1
  else
    echo "recording share action not found"
  fi
  if tap_by_text "选段解码"; then
    sleep 2
    shot 06b2-clip-sheet.png
    capture_ui screens/ui-clip-sheet.xml
    # The recording inherits the receive mode; for this pass, choose a fixed
    # mode in the clip sheet. The choice is remembered for later fast/replay.
    if tap_by_text "更换"; then
      sleep 2
      shot 06b1c-clip-mode.png
      capture_ui screens/ui-clip-mode.xml
      if tap_by_text "Robot 36"; then
        sleep 2
      else
        echo "Robot 36 clip mode not found"
      fi
    else
      echo "clip mode change action not found"
    fi
    shot 06b1d-clip-mode-robot36.png
    capture_ui screens/ui-clip-mode-robot36.xml
    if tap_by_text "全选"; then
      sleep 1
    fi
    if tap_by_text "解码选区"; then
      sleep 1
      shot 06b3-clip-start.png
      sleep 8
      shot 06b4-clip-complete.png
      capture_ui screens/ui-clip-complete.xml
    else
      echo "clip decode action not found"
    fi
    # Return to Archive → 录音 for the full-range fast decode path. The
    # recording's chosen mode was persisted, so the row should now show it.
    adb shell input tap 675 2280
    sleep 2
    if tap_by_text "录音"; then
      sleep 2
      shot 06b4b-recordings-mode.png
      capture_ui screens/ui-recordings-mode.xml
    fi
  else
    echo "clip decode action not found"
  fi
  if tap_by_text "快速解码"; then
    sleep 1
    shot 06c-fast-start.png
    sleep 7
    shot 06d-fast-complete.png
    capture_ui screens/ui-fast-complete.xml
    # The session gallery keeps a completed image after the decoder moves on.
    # Scroll to the "本次接收" row and open it.
    gallery_opened=0
    for _ in 1 2 3; do
      if tap_by_text "查看"; then
        gallery_opened=1
        break
      fi
      adb shell input swipe 540 1900 540 800 300
      sleep 1
    done
    if [ "${gallery_opened}" = "1" ]; then
      sleep 2
      shot 06d1-session-gallery.png
      capture_ui screens/ui-session-gallery.xml
      adb shell input keyevent 4
      sleep 1
    else
      echo "session gallery entry not found"
    fi
    # Back to Archive → 录音 for the paced 2× replay path.
    adb shell input tap 675 2280
    sleep 2
    if tap_by_text "录音"; then
      sleep 2
      if tap_by_text "回放 2×"; then
        sleep 2
        shot 06e-replay-start.png
        sleep 22
        shot 06f-replay-complete.png
        capture_ui screens/ui-replay-complete.xml
      else
        echo "2x replay button not found"
      fi
    else
      echo "recordings tab not found on second visit"
    fi
  else
    echo "fast decode button not found"
  fi
else
  echo "recordings tab not found"
fi

# 02 Encode.
adb shell input tap 405 2280
sleep 3
shot 08-encode.png
capture_ui screens/ui-encode.xml

# Encoder presets: save the current config, switch framing, save a second
# preset, then load the first one. This proves multiple remembered configs.
if tap_by_text "存为预设" || tap_by_text "管理预设"; then
  sleep 2
  shot 08b-preset-sheet.png
  capture_ui screens/ui-preset-sheet.xml
  if tap_by_text "保存为预设"; then
    sleep 2
    shot 08c-preset-saved.png
    capture_ui screens/ui-preset-saved.xml
  else
    echo "preset save button not found"
  fi
  if tap_by_text "裁切"; then
    sleep 2
  fi
  if tap_by_text "管理预设"; then
    sleep 2
    if tap_by_text "保存为预设"; then
      sleep 2
      shot 08d-preset-two.png
      capture_ui screens/ui-preset-two.xml
    fi
  fi
  if tap_by_text "预设 1"; then
    sleep 2
    shot 08e-preset-loaded.png
    capture_ui screens/ui-preset-loaded.xml
  fi
else
  echo "preset entry not found"
fi

# Save an editable encode project, reopen it via the same button, then via
# the saved-edits sheet. The text layer must still be editable.
if tap_by_text "编辑图像"; then
  sleep 2
  shot 08g-encode-editor.png
  if tap_by_text "文字"; then
    sleep 2
    if tap_by_text "输入文字"; then
      sleep 1
    fi
    adb shell input text "CQ"
    sleep 1
    if tap_by_text "完成"; then
      sleep 2
    else
      echo "inline text done button not found (encode editor)"
    fi
    if tap_by_text "用于编码"; then
      sleep 3
    fi
    shot 08h-encode-edited.png
    capture_ui screens/ui-encode-edited.xml
    if tap_by_text "编辑图像"; then
      sleep 3
      shot 08i-encode-reopen.png
      capture_ui screens/ui-encode-reopen.xml
      if tap_by_text "取消"; then
        sleep 1
      fi
    fi
    if tap_by_text "编辑记录"; then
      sleep 2
      shot 08j-edit-records.png
      capture_ui screens/ui-edit-records.xml
      if tap_by_text "打开"; then
        sleep 3
        shot 08k-edit-record-open.png
        capture_ui screens/ui-edit-record-open.xml
        if tap_by_text "取消"; then
          sleep 1
        fi
      fi
    fi
  fi
else
  echo "encode editor entry not found"
fi

# The presets block pushes TX/WAV controls below the fold.
adb shell input swipe 540 1850 540 850 300
sleep 1
adb shell input swipe 540 1850 540 850 300
sleep 1
shot 08f-encode-controls.png

# TX: start playback, capture progress, stop, then try the WAV save/share paths.
if tap_by_text "播放编码音频"; then
  sleep 3
  shot 12-encode-playing.png
  capture_ui screens/ui-encode-playing.xml
  sleep 3
  shot 13-encode-playing2.png
  if tap_by_text "停止播放"; then
    sleep 1
    shot 14-encode-stopped.png
  fi
else
  echo "play button not found by text"
fi
sleep 1
if tap_by_text "保存 WAV"; then
  sleep 5
  shot 15a-wav-saved.png
  capture_ui screens/ui-wav-saved.xml
  adb shell ls -l /sdcard/Download/SSTVpoem > screens/wav-dir.txt 2>&1 || true
else
  echo "save WAV not found by text"
fi
sleep 1
if tap_by_text "分享 WAV"; then
  sleep 4
  shot 15-export-share.png
  capture_ui screens/ui-export-share.xml
  adb shell input keyevent 4
  sleep 2
else
  echo "share WAV not found by text"
fi

# 04 Settings + scroll down.
adb shell input tap 945 2280
sleep 3
shot 09-settings.png
capture_ui screens/ui-settings.xml
adb shell input swipe 540 1800 540 900 400
sleep 1
shot 10-settings-lower.png

# Back to 01: exercise the real microphone path (permission was pre-granted,
# foreground service should start) then stop it. With -noaudio the emulator
# may not provide a usable capture device; this is reported as a UI error, not
# a crash, and is visible in the screenshots/logcat.
adb shell input tap 135 2280
sleep 2
if tap_by_text "开始守听"; then
  sleep 3
  shot 16-mic-listen.png
  capture_ui screens/ui-mic-listen.xml
  adb shell dumpsys activity services dev.dariondong.sstvpoem > screens/dumpsys-service.txt 2>&1 || true
  adb shell dumpsys notification --noredact 2>/dev/null | grep -A 6 -i sstvpoem > screens/notification.txt || true
  if tap_by_text "停止守听"; then
    sleep 2
    shot 17-mic-stopped.png
  fi
else
  echo "start-listening button not found by text"
fi

# A listening session must leave a WAV even when no image was decoded. The
# emulator runs without host audio, so this mostly proves finalisation/listing;
# the real microphone path shares the same recorder.
adb shell input tap 675 2280
sleep 2
if tap_by_text "录音"; then
  sleep 2
  shot 16b-recordings-rx.png
  capture_ui screens/ui-recordings-rx.xml
else
  echo "recordings tab not found after mic"
fi
adb shell input tap 135 2280
sleep 2

# Open the mode sheet on the receive page.
if tap_by_text "更换"; then
  sleep 2
  shot 11-mode-sheet.png
  capture_ui screens/ui-mode-sheet.xml
  adb shell input keyevent 4
  sleep 1
else
  echo "mode row not found by text"
fi

# About page: open Settings → 关于 SSTVpoem, capture the auto update check.
adb shell input tap 945 2280
sleep 2
# The settings page grew; bring the About row into view.
adb shell input swipe 540 1800 540 900 400
sleep 1
adb shell input swipe 540 1800 540 900 400
sleep 1
if tap_by_text "关于 SSTVpoem"; then
  sleep 2
  shot 18-about.png
  # The page checks GitHub on open; allow API/fallback + layout to settle.
  sleep 10
  shot 19-about-update.png
  capture_ui screens/ui-about.xml
  if tap_by_text "查看更新内容"; then
    sleep 2
    shot 20-release-notes.png
    adb shell input keyevent 4
    sleep 1
  fi

  # Optional real self-update check. Run with release_tag=<older release> and
  # update_test=true, after a newer release is published. The About page must
  # be showing an update; tap through download, SHA-256 verification, the
  # Android installer, then report the installed version.
  if [ "${UPDATE_TEST:-false}" = "true" ]; then
    if tap_by_text "下载并安装"; then
      sleep 3
      shot 21-update-downloading.png
      capture_ui screens/ui-update-downloading.xml
      ready=0
      for _ in $(seq 1 60); do
        if tap_by_text "安装更新"; then
          ready=1
          break
        fi
        sleep 2
      done
      if [ "${ready}" = "1" ]; then
        sleep 2
        shot 22-update-ready.png
        sleep 2
        capture_ui screens/ui-installer.xml
        if tap_by_text "Update"; then
          echo "tapped installer Update"
        elif tap_by_text "Install"; then
          echo "tapped installer Install"
        else
          echo "installer confirm button not found; see ui-installer.xml"
        fi
        sleep 8
        shot 23-update-installed.png
        capture_ui screens/ui-after-install.xml
        echo "Version after installer: $(adb shell dumpsys package dev.dariondong.sstvpoem | grep versionName | head -n1)"
      else
        echo "update never reached READY; see ui-update-downloading.xml"
        capture_ui screens/ui-update-not-ready.xml
      fi
    else
      echo "no update offered on About page; see ui-about.xml"
    fi
  fi
  adb shell input keyevent 4
  sleep 1
else
  echo "about link not found by text"
fi

# Relaunch persistence: mode/fit and saved presets must survive a cold start.
adb shell am force-stop dev.dariondong.sstvpoem
sleep 2
adb shell am start -W -n dev.dariondong.sstvpoem/.MainActivity >/dev/null 2>&1 || true
sleep 8
adb shell input tap 405 2280
sleep 4
shot 21-relaunch-encode.png
capture_ui screens/ui-relaunch-encode.xml
if tap_by_text "管理预设"; then
  sleep 2
  shot 21b-relaunch-presets.png
  capture_ui screens/ui-relaunch-presets.xml
  adb shell input keyevent 4
  sleep 1
fi
if tap_by_text "编辑记录"; then
  sleep 2
  shot 21c-relaunch-edits.png
  capture_ui screens/ui-relaunch-edits.xml
  if tap_by_text "打开"; then
    sleep 3
    shot 21d-relaunch-edit-open.png
    capture_ui screens/ui-relaunch-edit-open.xml
    if tap_by_text "取消"; then
      sleep 1
    fi
  fi
fi

# External MP3 open: push a 44.1 kHz stereo MP3 (Robot 36 demo) into the device's
# Music folder, get a content URI, then invoke SSTVpoem via ACTION_VIEW. The app
# must use its registered intent filters, switch to Receive, decode with
# MediaCodec, auto-archive the image and show the "已自动保存" state.
adb push tools/qa/demo_robot36_44100_stereo.mp3 /sdcard/Music/sstvpoem_qa_demo.mp3
adb shell chmod 644 /sdcard/Music/sstvpoem_qa_demo.mp3 2>/dev/null || true
rm -f screens/mp3-query.txt
# Android 11+ ignores the old MEDIA_SCANNER_SCAN_FILE broadcast. Try every public
# scan mechanism (the media shell service, media_scanner, content calls, the
# legacy broadcast, and a direct MediaStore insert as a last resort); all output
# goes into the artifact so a version that changed the CLI is diagnosable.
{
  echo '--- cmd media scanner scan ---'
  adb shell cmd media scanner scan /sdcard/Music/sstvpoem_qa_demo.mp3 2>&1 || true
  echo '--- cmd media_provider scan ---'
  adb shell cmd media_provider scan /sdcard/Music/sstvpoem_qa_demo.mp3 2>&1 || true
  echo '--- cmd media_scanner scan-file ---'
  adb shell cmd media_scanner scan-file /sdcard/Music/sstvpoem_qa_demo.mp3 2>&1 || true
  echo '--- content call scan_file ---'
  adb shell content call --uri content://media --method scan_file \
    --arg /sdcard/Music/sstvpoem_qa_demo.mp3 2>&1 || true
  echo '--- content call scan_volume ---'
  adb shell content call --uri content://media --method scan_volume \
    --arg volume_name=external --arg scan_always=true 2>&1 || true
  echo '--- broadcast scan file ---'
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d file:///sdcard/Music/sstvpoem_qa_demo.mp3 2>&1 || true
  echo '--- content insert fallback ---'
  adb shell content insert --uri content://media/external/audio/media \
    --bind _data:s:/sdcard/Music/sstvpoem_qa_demo.mp3 \
    --bind _display_name:s:sstvpoem_qa_demo.mp3 \
    --bind mime_type:s:audio/mpeg \
    --bind title:s:sstvpoem_qa_demo \
    --bind duration:l:37746 \
    --bind is_music:i:1 2>&1 || true
} > screens/mp3-scan.txt
sleep 3
MEDIA_URI=""
for _ in $(seq 1 20); do
  # Fetch the whole (small, emulator-clean) audio collection and pick our row.
  # Passing a quoted --where through `adb shell` is unreliable: the device shell
  # strips the quotes and MediaProvider rejects the bare token. No projection /
  # where avoids that parsing trap entirely.
  AUDIO_ROWS="$(adb shell content query --user 0 --uri content://media/external/audio/media 2>&1)"
  echo "${AUDIO_ROWS}" >> screens/mp3-query.txt
  # The row also contains bucket_id=/artist_id=/album_id=; match only the
  # standalone `_id=` field (space or comma before it), never the suffix of
  # another column. (The previous greedy pattern picked bucket_id.)
  MP3_ROW="$(echo "${AUDIO_ROWS}" | grep 'sstvpoem_qa_demo.mp3' | head -n1)"
  MEDIA_ID="$(echo "${MP3_ROW}" | grep -oE ' _id=[0-9]+' | head -n1 | cut -d= -f2 | tr -d '\r')"
  if [ -n "${MEDIA_ID:-}" ]; then
    MEDIA_URI="content://media/external/audio/media/${MEDIA_ID}"
    break
  fi
  sleep 2
done
echo "${MEDIA_URI}" > screens/mp3-open-uri.txt
if [ -n "${MEDIA_URI}" ]; then
  for typ in 'audio/mpeg' 'audio/*' 'application/octet-stream'; do
    safe="$(echo "$typ" | tr '/*' '__')"
    adb shell cmd package query-activities --user 0 -a android.intent.action.VIEW \
      -c android.intent.category.DEFAULT -d "${MEDIA_URI}" -t "$typ" \
      > "screens/mp3-view-${safe}.txt" 2>&1 || true
    adb shell cmd package query-activities --user 0 -a android.intent.action.SEND \
      -t "$typ" > "screens/mp3-send-${safe}.txt" 2>&1 || true
    adb shell cmd package query-activities --user 0 -a android.intent.action.SEND_MULTIPLE \
      -t "$typ" > "screens/mp3-sendmulti-${safe}.txt" 2>&1 || true
    if grep -q 'dev.dariondong.sstvpoem.MainActivity' "screens/mp3-send-${safe}.txt"; then
      echo "SEND resolver includes SSTVpoem for $typ"
    else
      echo "SEND resolver MISSING SSTVpoem for $typ"
    fi
  done
else
  adb shell cmd package query-activities --user 0 -a android.intent.action.VIEW \
    -c android.intent.category.DEFAULT -t audio/mpeg \
    > screens/mp3-view-audio_mpeg.txt 2>&1 || true
fi
adb shell cmd package query-activities --user 0 -a android.intent.action.SEND \
  -t audio/mpeg > screens/mp3-send-resolvers.txt 2>&1 || true
# Try the Android Sharesheet for the MP3 (no explicit component). This is what
# "分享" from another app shows; SSTVpoem must be one of the targets for both
# audio/mpeg and generic octet-stream shares.
if [ -n "${MEDIA_URI}" ]; then
  adb shell am start -a android.intent.action.SEND -t audio/mpeg \
    --eu android.intent.extra.STREAM "${MEDIA_URI}" \
    > screens/mp3-sharesheet-start.txt 2>&1 || true
  sleep 4
  shot 21d-mp3-sharesheet.png
  capture_ui screens/ui-mp3-sharesheet.xml
  adb shell input keyevent 4
  sleep 1
fi
adb shell am force-stop dev.dariondong.sstvpoem
sleep 1
if [ -n "${MEDIA_URI}" ]; then
  adb shell am start -W -a android.intent.action.VIEW -d "${MEDIA_URI}" -t audio/mpeg \
    dev.dariondong.sstvpoem/.MainActivity \
    > screens/mp3-am-start.txt 2>&1 || true
else
  echo "MP3 not indexed in MediaStore; see mp3-scan.txt" > screens/mp3-am-start.txt
fi
sleep 25
shot 22-mp3-decode.png
capture_ui screens/ui-mp3-decode.xml
adb shell input swipe 540 1800 540 900 300
sleep 1
shot 22b-mp3-decode-lower.png
capture_ui screens/ui-mp3-decode-lower.xml
adb shell input tap 675 2280
sleep 4
shot 23-mp3-archived.png
capture_ui screens/ui-mp3-archived.xml
adb shell dumpsys activity activities > screens/mp3-dumpsys-activity.txt 2>&1 || true
adb shell content query --user 0 --uri content://media/external/audio/media \
  > screens/mp3-final-query.txt 2>&1 || true

# App logcat (only the app process, if it is still alive).
PID="$(adb shell pidof dev.dariondong.sstvpoem 2>/dev/null | tr -d '\r' || true)"
if [ -n "${PID:-}" ]; then
  adb logcat -d --pid="${PID}" > screens/logcat-app.txt || true
fi
adb logcat -d -s AndroidRuntime:E > screens/logcat-crash.txt || true
exit 0
