# Softify Web Client

Web player built with **React 19**, **TypeScript**, **Vite**, **Tailwind CSS v4**, **shadcn/ui**, **react-useanimations**, and **Material 3** design tokens.

## Capabilities

- **Material 3 Responsive Layout**: Dark/light theme toggle driven by `--md-sys-*` CSS variables and custom Flaticon icon assets (`public/icons/`).
- **Web Audio 10-Band DSP Equalizer**: Real-time `AudioContext`, 10 `BiquadFilterNode` frequency bands, presets (`Flat`, etc.), and loudness gain scaling (`Normal`, `Loud`, `Quiet`, `Off`).
- **Playback & Lyrics**: Supports local audio file loading, catalog/iTunes preview search, playback controls (shuffle, repeat, mute, seek), and synced LRC lyrics fetched from LRCLIB.
- **Fleet Health Indicator**: Checks `http://localhost:3000/health` for optional local `server/` connectivity.

## Development

```bash
cd web
npm ci
npm run dev
```

## Scripts

- `npm run dev` — Start the Vite development server
- `npm run typecheck` — Run `tsc --noEmit`
- `npm run build` — Run `tsc -b && vite build` into `dist/`
- `npm run lint` — Run ESLint
- `npm run preview` — Preview the production build locally
