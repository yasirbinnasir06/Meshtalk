# MeshTalk (Phase 2)

Offline, Bluetooth-Low-Energy-only messenger. No internet permission, no cloud, no Firebase.

## Modules
- `:domain`    pure Kotlin: models, repository interfaces, use cases, `MessagingEngine`, E2E crypto, packet codec
- `:data`      DataStore (profile, settings, contacts), SQLite messages, Android Keystore key wrapping
- `:bluetooth` BLE: scanner, advertiser, GATT server + client (`BleMessageTransport`), relay
- `:app`       Jetpack Compose UI (Material 3), navigation, QR generation + camera scanning

## How messaging works
1. Pair in person: each phone shows a QR containing name + id + public key; each scans the other.
2. Sending encrypts (ECDH P-256 -> HKDF -> AES-256-GCM), stores the message as *Waiting*, queues a packet.
3. Every phone with messaging on advertises the MeshTalk GATT service and runs a GATT server.
4. The sender scans, connects to nearby MeshTalk phones, reads their identity and writes the packet in chunks.
   Delivered to the recipient = "Delivered"; handed to a relay = "Handed to a relay".
5. Relay Mode (OFF by default): a relay-enabled phone accepts packets for others and forwards them (ttl-1).

BLE contract for the future iOS client: `bluetooth/.../MeshTalkBle.kt` and `domain/.../PacketCodec.kt`.

## Testing on two phones
Install on both, create usernames, pair (each scans the other's QR), keep both apps open on screen,
grant Bluetooth permissions, open the chat and send. Test relay with three phones (A and C out of range of each other,
B with Relay Mode ON in between).

## Known limits
- Works only while the app is open (no background/foreground service yet).
- Not yet verified on real devices. BLE behaviour varies by phone model; expect to tune timings.
- No forward secrecy; relays see routing metadata. Messages are stored unencrypted in app-private storage.
- No delivery acknowledgements from the final recipient back to a sender who used a relay.
