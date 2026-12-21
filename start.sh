#!/bin/sh
# Starts the Glint helper on the connected phone (needed once per reboot).
adb shell 'P=$(pm path dev.glint | cut -d: -f2); nohup app_process -Djava.class.path=$P /system/bin dev.glint.Server >/dev/null 2>&1 &' && echo "Glint helper started"
