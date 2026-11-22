export type LogStatus = 'DONE' | 'PARTIAL' | 'MISSED';
export type TodayStatus = LogStatus | 'PENDING' | 'NOT_SCHEDULED';

/** Shape consumed by <hl-activity-summary>; maps 1:1 to analytics ActivitySummary. */
export interface ActivitySummaryData {
  activityId: string;
  name: string;
  category?: string | null;
  frequency: 'DAILY' | 'WEEKLY';
  daysOfWeek: string[] | string;
  preferredTime?: string | null;
  currentStreak: number;
  longestStreak?: number;
  completionRate: number;
  todayStatus: TodayStatus;
  challengeName?: string | null;
}

export interface ChallengeData {
  id: string;
  name: string;
  description?: string | null;
  category?: string | null;
  visibility: 'PUBLIC' | 'PRIVATE';
  startDate: string;
  endDate: string;
  targetPerWeek?: number | null;
  participantCount: number;
  joined: boolean;
  myRole?: 'OWNER' | 'MEMBER' | null;
  pendingInviteId?: string | null;
}

export interface ProviderData { id: string; name: string; metrics: string[]; }

export interface ConnectionData {
  id: string;
  provider: string;
  status: string;
  lastEventAt?: string | null;
  mappings: { metric: string; activityId: string; activityName?: string | null; targetValue?: number | null }[];
}

export interface ScheduleSnapshot { frequency: string; daysOfWeek: string[]; preferredTime: string | null; }

export interface RecommendationData {
  id: string;
  activityId: string;
  activityName: string;
  type: 'TIME_SHIFT' | 'FREQUENCY_ADJUST';
  status: 'PENDING' | 'ACCEPTED' | 'DISMISSED' | string;
  title: string;
  rationale: string;
  confidence: number;
  current: ScheduleSnapshot;
  suggested: ScheduleSnapshot;
  evidence?: Record<string, unknown> | null;
}

export interface ChartDataset { label: string; data: number[]; color?: string; }
