#!/data/data/com.termux/files/usr/bin/bash
set -eu
cd "$(dirname "$0")"
command -v rclone >/dev/null || pkg install rclone
folder=$(tr -d '\r\n' <folder.txt)
cfg="$HOME/.muzi.conf"
if ! rclone --config "$cfg" listremotes | grep -qx 'muziread:'; then
 rclone --config "$cfg" config create muziread drive scope drive.readonly root_folder_id "$folder" skip_shortcuts true >/dev/null
fi
echo "Open http://127.0.0.1:18647 in Chrome"
rclone --config "$cfg" serve http muziread: --drive-root-folder-id "$folder" --drive-skip-shortcuts --addr 127.0.0.1:18647 --template player.html --include-from audio.txt --ignore-case --read-only --dir-cache-time 30s --poll-interval 0
