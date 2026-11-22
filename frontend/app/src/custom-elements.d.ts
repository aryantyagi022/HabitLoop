// Teaches svelte-check about the Lit custom elements so props and `onhl-*` events are typed.
import type { HTMLAttributes } from 'svelte/elements';
import type {
  ActivitySummaryData, ChallengeData, ChartDataset, ConnectionData, ProviderData, RecommendationData
} from '@habitloop/components';

type Ev<T> = (e: CustomEvent<T>) => void;
type Base = HTMLAttributes<HTMLElement>;

declare module 'svelte/elements' {
  export interface SvelteHTMLElements {
    'hl-activity-summary': Base & {
      activity?: ActivitySummaryData; busy?: boolean; readonly?: boolean;
      'onhl-log'?: Ev<{ activityId: string; status: 'DONE' | 'PARTIAL' | 'MISSED' }>;
      'onhl-open'?: Ev<{ activityId: string }>;
    };
    'hl-challenge-card': Base & {
      challenge?: ChallengeData; busy?: boolean;
      'onhl-join'?: Ev<{ challengeId: string }>; 'onhl-leave'?: Ev<{ challengeId: string }>;
      'onhl-open'?: Ev<{ challengeId: string }>;
      'onhl-invite-accept'?: Ev<{ challengeId: string; inviteId: string }>;
      'onhl-invite-decline'?: Ev<{ challengeId: string; inviteId: string }>;
    };
    'hl-partner-tile': Base & {
      provider?: ProviderData; connection?: ConnectionData | null; busy?: boolean;
      'onhl-connect'?: Ev<{ provider: string }>;
      'onhl-disconnect'?: Ev<{ connectionId: string; provider: string }>;
      'onhl-configure'?: Ev<{ connectionId: string; provider: string }>;
      'onhl-test-event'?: Ev<{ connectionId: string; metric: string; value: number }>;
    };
    'hl-chart-widget': Base & {
      type?: 'line' | 'bar' | 'doughnut'; heading?: string; subtitle?: string; labels?: string[];
      datasets?: ChartDataset[]; percent?: boolean; stacked?: boolean;
    };
    'hl-recommendation-card': Base & {
      recommendation?: RecommendationData; busy?: boolean;
      'onhl-accept'?: Ev<{ recommendationId: string; activityId: string }>;
      'onhl-dismiss'?: Ev<{ recommendationId: string; activityId: string }>;
    };
  }
}
export {};
