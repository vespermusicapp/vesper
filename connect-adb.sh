#!/bin/bash

export ADB_SERVER_SOCKET=tcp:127.0.0.1:15037
export PATH="$HOME/Android/Sdk/platform-tools:$PATH"

echo "Connecting to local ADB server..."
adb devices -l
