# Home Assistant test setup

Home Assistant with the **Homematic(IP) Local** integration against a **virtual CCU**
([godevccu](https://github.com/SukramJ/godevccu)), https via Caddy with its internal CA. For
developing the Home Assistant data source; no real devices involved. Runs only while you test.

Simulated devices: HmIP-FAL230-C10, HmIP-FALMOT-C12 (floor heating actuators), HmIP-WTH-2,
HmIP-STHD (wall thermostats).

## Start / stop
```bash
scripts/ha-test/setup.sh                                # once: config + integration
docker compose -f scripts/ha-test/docker-compose.yml up -d --build
docker compose -f scripts/ha-test/docker-compose.yml down   # stop (data stays in data/)
```
Optional: `HA_TEST_HOST=<mac-name>.local` before `up` adds that name to the certificate (phone
in the LAN).

## First run
1. Open http://localhost:8123, create the owner user.
2. Settings → Devices & services → Add integration → "Homematic(IP) Local":
   host `ccu`, username `Admin`, password `test`, TLS off, interface **HmIP-RF** only
   (port 2010).
3. The app reaches HA at `https://10.0.2.2:8443` (emulator) or `https://<mac-name>.local:8443`.
   The certificate comes from Caddy's internal CA (`data/caddy/pki/authorities/local/root.crt`).

Reset: `down`, then delete `data/`.

Devices missing in HA (no `climate.*`)? Homematic(IP) Local may hold them as "new devices" waiting
for confirmation: Settings → Repairs → confirm each device (or `POST /api/repairs/issues/fix` with
`handler` `homematicip_local` and the `devices_delayed|…` issue id, then post `{}` to the flow).
