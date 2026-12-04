import React from 'react';
import { CheckCircle2, Loader2, Radio, XOctagon } from 'lucide-react';
import type { ReviewStage, TelemetryView } from '../types';

const PIPELINE_STAGES: ReviewStage[] = [
  'QUEUED',
  'PARSING',
  'SCANNING_STATIC',
  'ANALYZING_AI',
  'PATCH_PROPOSED',
  'VERIFIED',
];

interface PipelineTelemetryBarProps {
  currentStage: ReviewStage;
  telemetry: TelemetryView[];
}

export const PipelineTelemetryBar: React.FC<PipelineTelemetryBarProps> = ({
  currentStage,
  telemetry,
}) => {
  const stageLatencyMap = new Map<ReviewStage, number>();
  telemetry.forEach((t) => stageLatencyMap.set(t.newStage, t.latencyMs));

  const currentIdx = PIPELINE_STAGES.indexOf(currentStage);
  const isFailed = currentStage === 'FAILED';
  const isComplete = currentStage === 'VERIFIED' || currentStage === 'OVERRIDDEN';

  return (
    <div className="rounded-xl border border-zinc-800 bg-zinc-950 p-4">
      <div className="mb-3 flex items-center justify-between">
        <div className="flex items-center gap-2 text-xs font-medium uppercase tracking-wider text-zinc-300">
          <Radio
            className={`h-3.5 w-3.5 ${
              isComplete || isFailed ? 'text-white' : 'animate-pulse text-white'
            }`}
          />
          Live SSE Pipeline Telemetry
        </div>
        <span className="font-mono text-[11px] text-zinc-400">
          Stage: <span className="text-white">{currentStage}</span>
        </span>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-6">
        {PIPELINE_STAGES.map((stage, idx) => {
          const completed = isComplete || (currentIdx > idx && !isFailed);
          const active = currentStage === stage && stage !== 'VERIFIED' && !isFailed;
          const latency = stageLatencyMap.get(stage);

          return (
            <div
              key={stage}
              className={`rounded-lg border px-2.5 py-2 transition ${
                completed
                  ? 'border-zinc-700 bg-zinc-900'
                  : active
                  ? 'border-white bg-zinc-900'
                  : 'border-zinc-800/80 bg-black opacity-55'
              }`}
            >
              <div className="flex items-center justify-between gap-1">
                <span className="truncate font-mono text-[10px] font-semibold text-white">
                  {stage}
                </span>
                {completed ? (
                  <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-white" />
                ) : active ? (
                  <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-white" />
                ) : isFailed && idx === currentIdx ? (
                  <XOctagon className="h-3.5 w-3.5 shrink-0 text-rose-400" />
                ) : null}
              </div>
              <div className="mt-1 font-mono text-[10px] text-zinc-400">
                {latency !== undefined ? `${latency} ms` : 'pending'}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
};
