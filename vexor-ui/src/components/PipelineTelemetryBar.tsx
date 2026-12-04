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
    <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
      <div className="mb-3 flex items-center justify-between">
        <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-300">
          <Radio className={`h-3.5 w-3.5 ${isComplete || isFailed ? 'text-emerald-400' : 'animate-pulse text-indigo-400'}`} />
          Live SSE Pipeline Telemetry
        </div>
        <span className="font-mono text-[11px] text-slate-400">
          Stage: <span className={currentStage === 'OVERRIDDEN' ? 'text-amber-300' : 'text-indigo-300'}>{currentStage}</span>
        </span>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-6">
        {PIPELINE_STAGES.map((stage, idx) => {
          const completed =
            isComplete || (currentIdx > idx && !isFailed);
          const active = currentStage === stage && stage !== 'VERIFIED' && !isFailed;
          const latency = stageLatencyMap.get(stage);

          return (
            <div
              key={stage}
              className={`rounded-lg border px-2.5 py-2 transition ${
                completed
                  ? 'border-emerald-500/40 bg-emerald-500/10'
                  : active
                  ? 'border-indigo-500/60 bg-indigo-500/15'
                  : 'border-slate-800 bg-slate-950/60 opacity-60'
              }`}
            >
              <div className="flex items-center justify-between gap-1">
                <span className="truncate font-mono text-[10px] font-semibold text-slate-200">
                  {stage}
                </span>
                {completed ? (
                  <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-emerald-400" />
                ) : active ? (
                  <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-indigo-400" />
                ) : isFailed && idx === currentIdx ? (
                  <XOctagon className="h-3.5 w-3.5 shrink-0 text-rose-400" />
                ) : null}
              </div>
              <div className="mt-1 font-mono text-[10px] text-slate-400">
                {latency !== undefined ? `${latency} ms` : 'pending'}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
};
