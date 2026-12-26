// Accès aux données utilisé par les fonctions serveur. L'interface permet de tester
// la logique sans base de données (MemoryStore dans les tests).

export type Platform = "android" | "ios";
export type EventType =
  | "lost" | "recovered" | "threshold_crossed" | "sentinel_offline" | "low_battery" | "line_outage" | "line_restored";
export type NotifState = "queued" | "sent" | "failed" | "confirmed" | "email_sent";

export interface User { id: string; email: string | null }

export interface AppDevice {
  id: string;
  user_id: string;
  platform: Platform;
  role: "sentinel" | "receiver";
  name: string;
  room: string | null;
  deleted_at: string | null;
}

export interface TrackedDevice { id: string; user_id: string; display_name: string; deleted_at: string | null }

export interface SentinelEvent {
  id: string;
  user_id: string;
  sentinel_device_id: string | null;
  tracked_device_id: string | null;
  type: EventType;
  occurred_at: string;
}

export interface Receiver { device_id: string; platform: Platform; token: string }

export interface NotificationStatus {
  id: string;
  event_id: string;
  target_device_id: string;
  state: NotifState;
  updated_at: string;
}

export interface ShareLink {
  id: string;
  user_id: string;
  storage_path: string;
  expires_at: string;
  revoked_at: string | null;
}

export interface Store {
  getUser(jwt: string): Promise<User | null>;
  rateLimit(key: string, limit: number, windowSeconds: number): Promise<boolean>;

  appDevice(id: string): Promise<AppDevice | null>;
  trackedDevice(id: string): Promise<TrackedDevice | null>;
  upsertPushToken(deviceId: string, userId: string, platform: Platform, token: string): Promise<void>;
  deletePushToken(deviceId: string): Promise<void>;
  recordHeartbeat(deviceId: string, battery: number | null, charging: boolean | null, appVersion: string | null): Promise<void>;

  seenByOtherSentinel(trackedDeviceId: string, sentinelId: string, withinSeconds: number): Promise<boolean>;
  insertEvent(e: Omit<SentinelEvent, "id"> & { idempotency_key: string }): Promise<{ event: SentinelEvent; duplicate: boolean }>;
  event(id: string): Promise<SentinelEvent | null>;
  receivers(userId: string, excludeDeviceId: string | null): Promise<Receiver[]>;
  setStatus(eventId: string, targetDeviceId: string, state: NotifState, error?: string): Promise<string>;
  statuses(eventId: string): Promise<NotificationStatus[]>;
  confirmNotification(id: string, userId: string): Promise<boolean>;
  /** Événements dont aucun récepteur n'a confirmé la notification depuis plus de [olderThanSeconds]. */
  unconfirmedEvents(olderThanSeconds: number): Promise<string[]>;
  /** L'utilisateur a vu l'alerte liée à cette notification. */
  acknowledgeEvent(notificationId: string, userId: string): Promise<void>;
  /** Alertes sans accusé dont le délai de relance de l'utilisateur est dépassé (jamais déjà relancées). */
  eventsToRelaunch(): Promise<string[]>;
  markRelaunched(eventId: string): Promise<void>;
  userEmail(userId: string): Promise<string | null>;
  userSettings(userId: string): Promise<Record<string, unknown>>;

  objectSize(path: string): Promise<number | null>;
  activeShareLinks(userId: string): Promise<number>;
  insertShareLink(userId: string, path: string, expiresAt: string): Promise<ShareLink>;
  signedUrl(path: string, ttlSeconds: number): Promise<string>;
  shareLink(id: string): Promise<ShareLink | null>;
  /** Liens expirés non révoqués, dont le fichier reste à effacer. */
  expiredShareLinks(): Promise<ShareLink[]>;
  hasActiveLink(path: string): Promise<boolean>;
  revokeShareLink(id: string): Promise<void>;
  deleteObject(path: string): Promise<void>;

  saveProviderToken(userId: string, provider: "apple" | "google", encryptedToken: string): Promise<void>;
  providerTokens(userId: string): Promise<{ provider: "apple" | "google"; token: string }[]>;
  deleteUserObjects(userId: string): Promise<void>;
  eraseUserData(userId: string): Promise<void>;
  deleteProviderTokens(userId: string): Promise<void>;
  endSessions(userId: string): Promise<void>;
  /** Vrai si une autre application du serveur a des données au nom de cet utilisateur. */
  usedByOtherApps(userId: string): Promise<boolean>;
  deleteUser(userId: string): Promise<void>;
  userIdByEmail(email: string): Promise<string | null>;
  createDeletionRequest(email: string, tokenHash: string, expiresAt: string): Promise<void>;
  consumeDeletionRequest(tokenHash: string): Promise<string | null>;

  versionPolicy(platform: Platform): Promise<{ min_supported: string; latest: string } | null>;
}
