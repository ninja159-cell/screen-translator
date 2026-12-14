#!/usr/bin/env bash
# How native/*/libespeak.so were made: eSpeak NG 1.51 (Ubuntu 24.04 source package),
# built as a static program for phones. The app runs it to make its own voice.
# eSpeak NG is GPL-3.0; source: `apt-get source espeak-ng` or https://github.com/espeak-ng/espeak-ng
set -euo pipefail
sudo apt-get install -y g++-aarch64-linux-gnu g++-arm-linux-gnueabihf autoconf automake libtool make
apt-get source espeak-ng
build() {  # $1 = compiler prefix, $2 = output, $3 = extra link flag
  rm -rf b && cp -r espeak-ng-1.51+dfsg b && cd b
  ./autogen.sh
  ./configure --host="$1" CC="$1-gcc" CXX="$1-g++" --disable-shared --enable-static \
      --without-pcaudiolib --without-sonic --without-async --with-extdict-ru=no CFLAGS="-O2 -fPIE" CXXFLAGS="-O2 -fPIE"
  make -j8 src/libespeak-ng.la src/espeak-ng.o
  "$1-g++" -O2 -s $3 -o "../$2" src/espeak-ng.o src/.libs/libespeak-ng.a -lpthread
  cd ..
}
build aarch64-linux-gnu arm64-v8a/libespeak.so -static-pie
build arm-linux-gnueabihf armeabi-v7a/libespeak.so -static
# Voice data: /usr/lib/x86_64-linux-gnu/espeak-ng-data from the espeak-ng-data package
# (only the languages the app offers), copied into app/src/main/assets/espeak-ng-data.
