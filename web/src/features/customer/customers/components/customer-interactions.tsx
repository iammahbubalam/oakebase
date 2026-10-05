import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { InteractionsTimeline, type InteractionsTimelineProps } from "./interactions-timeline.client";

export interface CustomerInteractionsProps extends InteractionsTimelineProps {
  state?: DehydratedState;
}

export function CustomerInteractions({ state, ...props }: CustomerInteractionsProps) {
  return (
    <HydrationBoundary state={state}>
      <InteractionsTimeline {...props} />
    </HydrationBoundary>
  );
}
