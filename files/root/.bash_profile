# 2H4Y // SYSTEM
[ -f ~/.bashrc ] && . ~/.bashrc
export LANG=de_DE.UTF-8
if [ -z "$H4Y_NOUI" ] && { [ "$(tty)" = /dev/tty1 ] || [ -n "$WSL_DISTRO_NAME" ]; } && [ -z "$H4Y_UI_STARTED" ]; then
  export H4Y_UI_STARTED=1
  /usr/local/bin/2h4y
fi
