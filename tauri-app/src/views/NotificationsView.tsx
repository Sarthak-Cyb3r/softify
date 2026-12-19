import React from "react";
import {
  ArrowLeft,
  Bell,
  CheckCheck,
  ExternalLink,
  Megaphone,
  RefreshCw,
  Sparkles,
  Trash2,
} from "lucide-react";
import type { RemoteNotification } from "../adminClient";
import type { DeepLinkTarget } from "../notifications";
import { parseDeepLink } from "../notifications";

export interface NotificationsViewProps {
  notifications: RemoteNotification[];
  unreadIds: Set<string>;
  onMarkAllRead: () => void;
  onClearAll: () => void;
  onBack: () => void;
  onNavigateDeepLink: (target: DeepLinkTarget) => void;
  onRefresh: () => void;
}

const CATEGORY_META: Record<
  string,
  { label: string; icon: React.ComponentType<{ className?: string }>; badgeClass: string }
> = {
  newReleases: {
    label: "New Release",
    icon: Sparkles,
    badgeClass: "bg-emerald-400/12 text-emerald-300 border-emerald-400/20",
  },
  appUpdates: {
    label: "App Update",
    icon: RefreshCw,
    badgeClass: "bg-indigo-400/12 text-indigo-300 border-indigo-400/20",
  },
  announcements: {
    label: "Announcement",
    icon: Megaphone,
    badgeClass: "bg-amber-200/12 text-amber-200 border-amber-200/20",
  },
};

function formatTimeAgo(iso: string): string {
  const ms = Date.now() - Date.parse(iso);
  if (!Number.isFinite(ms) || ms < 0) return "Just now";
  const sec = Math.floor(ms / 1000);
  if (sec < 60) return "Just now";
  const min = Math.floor(sec / 60);
  if (min < 60) return `${min}m ago`;
  const hr = Math.floor(min / 60);
  if (hr < 24) return `${hr}h ago`;
  const day = Math.floor(hr / 24);
  return `${day}d ago`;
}

export const NotificationsView: React.FC<NotificationsViewProps> = ({
  notifications,
  unreadIds,
  onMarkAllRead,
  onClearAll,
  onBack,
  onNavigateDeepLink,
  onRefresh,
}) => {
  return (
    <div className="sf-view-enter mx-auto max-w-3xl space-y-6 px-4 py-6 pb-20 sm:px-6 sm:py-8">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="space-y-2">
          <button
            type="button"
            onClick={onBack}
            className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#15151B] px-3.5 py-1.5 text-xs font-medium text-[#A6A6B2] hover:border-white/[0.16] hover:text-[#F5F5F7]"
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            Back
          </button>
          <h1 className="text-3xl sm:text-4xl font-extrabold tracking-tight text-[#F5F5F7]">
            Notifications
          </h1>
          <p className="text-sm text-[#A6A6B2]">
            Updates, releases, and announcements sent from Softify Control Room.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#15151B] px-3.5 py-2 text-xs font-medium text-[#F5F5F7] hover:bg-[#1E1E26]"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            Refresh
          </button>
          {unreadIds.size > 0 && (
            <button
              type="button"
              onClick={onMarkAllRead}
              className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#15151B] px-3.5 py-2 text-xs font-medium text-[#F5F5F7] hover:bg-[#1E1E26]"
            >
              <CheckCheck className="h-3.5 w-3.5" />
              Mark read
            </button>
          )}
          {notifications.length > 0 && (
            <button
              type="button"
              onClick={onClearAll}
              className="inline-flex items-center gap-1.5 rounded-full border border-red-400/20 bg-red-400/10 px-3.5 py-2 text-xs font-medium text-red-300 hover:bg-red-400/20"
            >
              <Trash2 className="h-3.5 w-3.5" />
              Clear
            </button>
          )}
        </div>
      </div>

      {notifications.length === 0 ? (
        <div className="rounded-[26px] border border-white/[0.07] bg-[#15151B] px-8 py-14 text-center">
          <div className="mx-auto mb-4 flex h-14 w-14 items-center justify-center rounded-2xl border border-white/[0.08] bg-[#0C0C10] text-[#767683]">
            <Bell className="h-6 w-6" />
          </div>
          <h2 className="text-base font-semibold text-[#F5F5F7]">
            All caught up
          </h2>
          <p className="mt-1.5 text-sm text-[#A6A6B2]">
            When a notification is pushed from the admin dashboard, it will appear right here.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {notifications.map((n) => {
            const meta = CATEGORY_META[n.category] ?? CATEGORY_META.announcements;
            const Icon = meta.icon;
            const isUnread = unreadIds.has(n.id);
            const target = n.deepLink ? parseDeepLink(n.deepLink) : null;
            return (
              <article
                key={n.id}
                className={`rounded-[22px] border p-5 transition-colors ${
                  isUnread
                    ? "border-amber-200/20 bg-[#191922]"
                    : "border-white/[0.07] bg-[#15151B]"
                }`}
              >
                <div className="flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2">
                    {isUnread && (
                      <span className="h-2 w-2 rounded-full bg-amber-200" />
                    )}
                    <span
                      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${meta.badgeClass}`}
                    >
                      <Icon className="h-3 w-3" />
                      {meta.label}
                    </span>
                  </div>
                  <span className="font-mono-tech text-[11px] text-[#767683]">
                    {formatTimeAgo(n.createdAt)}
                  </span>
                </div>

                <h3 className="mt-3 text-base font-bold text-[#F5F5F7]">
                  {n.title}
                </h3>
                <p className="mt-1.5 text-sm leading-relaxed text-[#A6A6B2]">
                  {n.body}
                </p>

                {target && (
                  <div className="mt-4">
                    <button
                      type="button"
                      onClick={() => onNavigateDeepLink(target)}
                      className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.1] bg-[#20202A] px-3.5 py-1.5 text-xs font-semibold text-[#F5F5F7] hover:bg-[#2A2A36]"
                    >
                      <ExternalLink className="h-3.5 w-3.5" />
                      Open {n.deepLink}
                    </button>
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
};
