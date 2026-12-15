export interface SoftifyThemeColors {
  bgBase: string;
  bgElevated: string;
  bgSurface: string;
  bgSurfaceHover: string;
  bgAccentSoft: string;
  borderSubtle: string;
  borderStrong: string;
  textPrimary: string;
  textSecondary: string;
  textMuted: string;
  accent: string;
  accentHover: string;
  accentContrast: string;
  danger: string;
  success: string;
}

export interface SoftifyThemeSurfaces {
  sidebar: string;
  playerBar: string;
  card: string;
  cardHover: string;
  pill: string;
  input: string;
  overlayBackdrop: string;
}

export interface SoftifyThemeGradients {
  heroGlow: string;
  artistBanner: string;
  artworkFallback: string;
  onboardingGlow: string;
}

export interface SoftifyThemeRadii {
  sm: string;
  md: string;
  lg: string;
  xl: string;
  pill: string;
}

export interface SoftifyThemeTypography {
  fontSans: string;
  fontDisplay: string;
  fontMono: string;
}

export interface SoftifySeasonalSlots {
  /** Future OTA seasonal theme identifier (e.g. "christmas-2026") */
  seasonId: string | null;
  /** Optional seasonal accent override */
  seasonalAccent: string | null;
  /** Optional seasonal ambient banner tint */
  bannerTint: string | null;
  /** Optional decorative badge label */
  badgeLabel: string | null;
}

export interface SoftifyTheme {
  id: string;
  name: string;
  colors: SoftifyThemeColors;
  surfaces: SoftifyThemeSurfaces;
  gradients: SoftifyThemeGradients;
  radii: SoftifyThemeRadii;
  typography: SoftifyThemeTypography;
  seasonalSlots: SoftifySeasonalSlots;
}

export const SOFTIFY_WARM_DARK: SoftifyTheme = {
  id: "softify-warm-dark",
  name: "Warm Espresso",
  colors: {
    bgBase: "#100E0D",
    bgElevated: "#171412",
    bgSurface: "#1F1B18",
    bgSurfaceHover: "#29231F",
    bgAccentSoft: "rgba(232, 168, 124, 0.14)",
    borderSubtle: "#2A2420",
    borderStrong: "#3A322C",
    textPrimary: "#F6F1EB",
    textSecondary: "#B4A99E",
    textMuted: "#7E746B",
    accent: "#E8A87C",
    accentHover: "#F0B992",
    accentContrast: "#14110F",
    danger: "#E86A60",
    success: "#7EC89B",
  },
  surfaces: {
    sidebar: "#151210",
    playerBar: "#151210",
    card: "#1B1715",
    cardHover: "#241F1C",
    pill: "#231E1B",
    input: "#13100F",
    overlayBackdrop: "rgba(16, 14, 13, 0.94)",
  },
  gradients: {
    heroGlow:
      "linear-gradient(135deg, rgba(232, 168, 124, 0.12) 0%, rgba(27, 23, 21, 0.96) 55%, rgba(21, 18, 16, 1) 100%)",
    artistBanner:
      "linear-gradient(135deg, #2B211B 0%, #1B1715 55%, #13100F 100%)",
    artworkFallback:
      "linear-gradient(135deg, #352922 0%, #1F1A17 100%)",
    onboardingGlow:
      "radial-gradient(circle at 50% 0%, rgba(232, 168, 124, 0.14), transparent 65%)",
  },
  radii: {
    sm: "0.625rem",
    md: "0.875rem",
    lg: "1.125rem",
    xl: "1.5rem",
    pill: "9999px",
  },
  typography: {
    fontSans: '"Inter", -apple-system, BlinkMacSystemFont, sans-serif',
    fontDisplay: '"Plus Jakarta Sans", "Inter", sans-serif',
    fontMono: '"JetBrains Mono", monospace',
  },
  seasonalSlots: {
    seasonId: null,
    seasonalAccent: null,
    bannerTint: null,
    badgeLabel: null,
  },
};

export function applyTheme(theme: SoftifyTheme = SOFTIFY_WARM_DARK): void {
  if (typeof document === "undefined") return;
  const root = document.documentElement;
  root.dataset.theme = theme.id;

  const vars: Record<string, string> = {
    "--sf-bg-base": theme.colors.bgBase,
    "--sf-bg-elevated": theme.colors.bgElevated,
    "--sf-bg-surface": theme.colors.bgSurface,
    "--sf-bg-surface-hover": theme.colors.bgSurfaceHover,
    "--sf-bg-accent-soft": theme.colors.bgAccentSoft,
    "--sf-border-subtle": theme.colors.borderSubtle,
    "--sf-border-strong": theme.colors.borderStrong,
    "--sf-text-primary": theme.colors.textPrimary,
    "--sf-text-secondary": theme.colors.textSecondary,
    "--sf-text-muted": theme.colors.textMuted,
    "--sf-accent": theme.seasonalSlots.seasonalAccent ?? theme.colors.accent,
    "--sf-accent-hover": theme.colors.accentHover,
    "--sf-accent-contrast": theme.colors.accentContrast,
    "--sf-danger": theme.colors.danger,
    "--sf-success": theme.colors.success,
    "--sf-surface-sidebar": theme.surfaces.sidebar,
    "--sf-surface-playerbar": theme.surfaces.playerBar,
    "--sf-surface-card": theme.surfaces.card,
    "--sf-surface-card-hover": theme.surfaces.cardHover,
    "--sf-surface-pill": theme.surfaces.pill,
    "--sf-surface-input": theme.surfaces.input,
    "--sf-grad-hero": theme.gradients.heroGlow,
    "--sf-grad-artist": theme.gradients.artistBanner,
    "--sf-grad-onboarding": theme.gradients.onboardingGlow,
    "--sf-radius-sm": theme.radii.sm,
    "--sf-radius-md": theme.radii.md,
    "--sf-radius-lg": theme.radii.lg,
    "--sf-radius-xl": theme.radii.xl,
    "--sf-radius-pill": theme.radii.pill,
    "--sf-font-sans": theme.typography.fontSans,
    "--sf-font-display": theme.typography.fontDisplay,
    "--sf-font-mono": theme.typography.fontMono,
  };

  for (const [key, value] of Object.entries(vars)) {
    root.style.setProperty(key, value);
  }
}
