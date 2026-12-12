# Testing

## Manual testing steps

* Upgrade from old version
* Subscribe to topic
  * With instant delivery
  * With other server
  * Deep link subscribe
* Sending messages
  * Tags/emojis
  * Titles
  * Priority, in particular that high/max priority messages vibrate
* Main view
  * Multi-delete 
  * Toggle global mute
* Detail view
  * Toggle per-topic mute
  * Toggle instant delivery
  * Send message while in detail view (should show notification)
  * Check if notifications get canceled when sending message
  * Clear notifications
  * Send test notification

## TeaCat release checks

Run `./gradlew :app:testFdroidDebugUnitTest :app:lintFdroidDebug :app:assembleFdroidRelease`.
Use a disposable device or emulator with an isolated ntfy server.

- Install the signed APK and verify that the launcher shows **ntfy (TeaCat)**. Check the package ID and signing fingerprint against the README.
- Subscribe to a test topic with instant delivery. Send a message over JSON and verify that it appears once.
- On Android 14, leave the alarms permission off, select WebSockets and have the server reject the first upgrade with HTTP 503. Check that the next attempt connects and receives a message without reopening the app.
- Have the server complete a normal WebSocket close handshake. Check that the client reconnects and receives another message. Unsubscribe during backoff and confirm retries stop.
- Test Wi-Fi changes and airplane mode. Verify recovery and check for duplicate notifications.
- Back up and restore the two keep-alive preferences. Also import an older backup with both fields absent.
