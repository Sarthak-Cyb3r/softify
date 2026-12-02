# Softify Device Command Center & Fleet Controller

Centralized device registry, heartbeat tracker, and access control backend for Softify clients. Available both as a **Pure-Rust Axum binary** (`server/rust/app`) and as the **Node.js/Express reference server** (`server/server.js`).

## Features

- **Device Registry & Telemetry**: Records connecting devices, operating systems, hardware models, IP addresses, app versions, and live activity timestamps.
- **Remote Kill-Switch & Access Control**: Allow/block toggle for any device, custom block reasons, maintenance mode, and remote device commands.
- **Fleet Policy Engine**: Supports `auto_allow` and `require_approval` policies, broadcast notices, config updates, and JSON/CSV fleet exports.
- **Exact Model Resolution**: `resolveExactDeviceModel` (`resolver.js` + Rust port in `rust/resolver-rs`) maps raw hardware model identifiers cleanly.

---

## Quick Start

### Option A: Pure-Rust Axum Server (`server/rust/app`)
Default port: `8080` (override with `PORT`).

```bash
cargo test --manifest-path server/rust/resolver-rs/Cargo.toml
cargo test --manifest-path server/rust/app/Cargo.toml
PORT=3000 cargo run --manifest-path server/rust/app/Cargo.toml
```

### Option B: Node.js Reference Server (`server/server.js`)
Default port: `3000` (override with `PORT`).

```bash
cd server
npm install
npm start
```

Open `http://localhost:3000` in your browser.

---

## Configuration

| Variable | Default | Description |
| :--- | :--- | :--- |
| `PORT` | `3000` (Node) / `8080` (Rust) | HTTP port to listen on |
| `ADMIN_KEY` | `admin123` | Bearer token / secret key for admin routes |

### Docker Deployment (Node.js container)
```bash
cd server
docker build -t softify-server .
docker run -d -p 3000:3000 -v softify-data:/app/data softify-server
```

---

## API Reference

- **Health & Public**: `GET /health`, `POST /api/device/sync`, `GET /api/device/status/:id`, `GET /api/notice`
- **Admin Endpoints** (`Authorization: Bearer <ADMIN_KEY>`):
  - `POST /api/admin/login`
  - `GET /api/admin/stats`
  - `GET /api/admin/devices`
  - `POST /api/admin/devices/:id/update`
  - `POST /api/admin/devices/:id/toggle`
  - `POST /api/admin/devices/:id/command`
  - `POST /api/admin/devices/:id/message`
  - `DELETE /api/admin/devices/:id`
  - `POST /api/admin/maintenance`
  - `GET /api/admin/config`, `POST /api/admin/config`
  - `GET /api/admin/logs`
  - `GET /api/admin/export`
