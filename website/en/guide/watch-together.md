# Watch together

Play, pause, seek and change episodes together with Jellyfin on other TVs, phones and computers (Jellyfin's SyncPlay). Emby doesn't have this feature.

## Create or join a group

Under **Watch together** in the sidebar, create a group or join an existing one. While you are in a group, press **Play** on a details page and it plays for everyone in the group. To leave, press **Leave the group** in the same place.

If you can't see it or can't use it, ask the server administrator to allow this account to use SyncPlay in the user settings.

## During playback

Pausing, seeking and changing episodes apply to the whole group, and Koi catches up automatically if it is too far off. A few things work differently in a group:

- The playback speed follows the group. You can't change it on your own.
- Intros and credits aren't skipped automatically. Koi only asks, so that it doesn't make the whole group jump.
- Films in several parts don't go on to the next part automatically, and you can't step frame by frame.
- Progress is always saved as usual. You can't use **Play without saving progress** or move playback to another device.
- If this TV loses its connection, the others keep watching. Once it is back online, it rejoins the group and catches up. If it was the only one in the group, or the server was restarted, the group is gone and this TV keeps playing on its own.
- If this TV can't play the current item, the others don't have to wait for it. Press **Retry** and it catches up.
- When the sleep timer runs out or you turn off the TV, this TV leaves the group and the others keep watching. If you disconnect headphones, the whole group pauses.
