import React, { useMemo, useState } from 'react';
import ReactDiffViewerPkg, { DiffMethod } from 'react-diff-viewer-continued';
import {
  Check,
  CheckCircle2,
  Columns2,
  Copy,
  Rows3,
  ShieldAlert,
  Sparkles,
  Wand2,
} from 'lucide-react';
import type { FindingSeverity, FindingView } from '../types';

const ReactDiffViewer =
  (ReactDiffViewerPkg as unknown as { default?: typeof ReactDiffViewerPkg }).default ??
  ReactDiffViewerPkg;

class DiffErrorBoundary extends React.Component<
  { fallback: React.ReactNode; children: React.ReactNode },
  { hasError: boolean }
> {
  constructor(props: { fallback: React.ReactNode; children: React.ReactNode }) {
    super(props);
    this.state = { hasError: false };
  }
  static getDerivedStateFromError() {
    return { hasError: true };
  }
  render() {
    return this.state.hasError ? this.props.fallback : this.props.children;
  }
}

interface SplitDiffWorkbenchProps {
  rawDiff: string;
  findings: FindingView[];
  onToggleSimulatePatch: (findingId: string, nextApplied: boolean) => void;
}

function buildOldAndNewCode(rawDiff: string, findings: FindingView[]): {
  oldCode: string;
  newCode: string;
} {
  const lines = rawDiff.replace(/\r\n/g, '\n').split('\n');
  const oldLines: string[] = [];
  const newLines: string[] = [];

  const patchReplacementByLine = new Map<number, string>();
  findings
    .filter((f) => f.applied)
    .forEach((f) => {
      const patchAdded = f.unifiedPatch
        .split('\n')
        .filter((l) => l.startsWith('+') && !l.startsWith('+++'))
        .map((l) => l.slice(1))
        .join('\n');
      if (patchAdded) {
        patchReplacementByLine.set(f.lineNumber, patchAdded);
      }
    });

  let inHunk = false;
  let newLineNo = 1;
  let hasHeaders = false;

  for (const line of lines) {
    if (
      line.startsWith('diff --git') ||
      line.startsWith('--- ') ||
      line.startsWith('+++ ') ||
      line.startsWith('index ')
    ) {
      hasHeaders = true;
      continue;
    }
    const hunk = /^@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@/.exec(line);
    if (hunk) {
      hasHeaders = true;
      inHunk = true;
      newLineNo = Number.parseInt(hunk[1], 10);
      continue;
    }
    if (!inHunk) continue;

    if (line.startsWith('+')) {
      const originalAdded = line.slice(1);
      const simulated = patchReplacementByLine.get(newLineNo);
      newLines.push(simulated ?? originalAdded);
      newLineNo++;
    } else if (line.startsWith('-')) {
      oldLines.push(line.slice(1));
    } else if (!line.startsWith('\\')) {
      const ctx = line.startsWith(' ') ? line.slice(1) : line;
      oldLines.push(ctx);
      newLines.push(ctx);
      newLineNo++;
    }
  }

  if (!hasHeaders) {
    lines.forEach((l, idx) => {
      const simulated = patchReplacementByLine.get(idx + 1);
      oldLines.push(l);
      newLines.push(simulated ?? l);
    });
  }

  return {
    oldCode: oldLines.join('\n'),
    newCode: newLines.join('\n'),
  };
}

const SEVERITY_BADGE: Record<FindingSeverity, string> = {
  CRITICAL: 'bg-white text-black border-white',
  HIGH: 'bg-zinc-900 text-white border-white/70',
  MEDIUM: 'bg-zinc-900 text-zinc-200 border-zinc-600',
  LOW: 'bg-black text-zinc-300 border-zinc-700',
  INFO: 'bg-black text-zinc-400 border-zinc-800',
};

const MONOCHROME_DIFF_STYLES = {
  variables: {
    dark: {
      diffViewerBackground: '#000000',
      diffViewerColor: '#f4f4f5',
      addedBackground: '#141416',
      addedColor: '#ffffff',
      removedBackground: '#0c0c0e',
      removedColor: '#a1a1aa',
      wordAddedBackground: '#27272a',
      wordRemovedBackground: '#18181b',
      addedGutterBackground: '#09090b',
      removedGutterBackground: '#09090b',
      gutterBackground: '#09090b',
      gutterBackgroundDark: '#050505',
      gutterColor: '#71717a',
      addedGutterColor: '#ffffff',
      removedGutterColor: '#71717a',
      highlightBackground: '#18181b',
      highlightGutterBackground: '#18181b',
      codeFoldGutterBackground: '#09090b',
      codeFoldBackground: '#09090b',
      emptyLineBackground: '#030303',
      codeFoldContentColor: '#71717a',
      diffViewerTitleBackground: '#09090b',
      diffViewerTitleColor: '#e4e4e7',
      diffViewerTitleBorderColor: '#27272a',
    },
  },
};

export const SplitDiffWorkbench: React.FC<SplitDiffWorkbenchProps> = ({
  rawDiff,
  findings,
  onToggleSimulatePatch,
}) => {
  const [splitView, setSplitView] = useState(true);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const handleCopyPatch = async (findingId: string, patch: string) => {
    await navigator.clipboard.writeText(patch);
    setCopiedId(findingId);
    window.setTimeout(() => setCopiedId((prev) => (prev === findingId ? null : prev)), 2000);
  };

  const { oldCode, newCode } = useMemo(
    () => buildOldAndNewCode(rawDiff, findings),
    [rawDiff, findings]
  );

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-zinc-800 bg-zinc-950 px-4 py-2.5">
        <div className="flex items-center gap-2 text-xs text-zinc-300">
          <ShieldAlert className="h-4 w-4 text-white" />
          <span>Interactive Split-Screen Diff &amp; Fix Simulator</span>
          <span className="rounded border border-zinc-800 bg-black px-2 py-0.5 font-mono text-[11px] text-zinc-200">
            {findings.filter((f) => f.applied).length}/{findings.length} patches simulated
          </span>
        </div>
        <div className="inline-flex rounded-lg border border-zinc-800 bg-black p-0.5">
          <button
            type="button"
            onClick={() => setSplitView(true)}
            className={`inline-flex items-center gap-1 rounded px-2.5 py-1 text-xs font-medium ${
              splitView ? 'bg-white text-black' : 'text-zinc-400 hover:text-white'
            }`}
          >
            <Columns2 className="h-3.5 w-3.5" />
            Split
          </button>
          <button
            type="button"
            onClick={() => setSplitView(false)}
            className={`inline-flex items-center gap-1 rounded px-2.5 py-1 text-xs font-medium ${
              !splitView ? 'bg-white text-black' : 'text-zinc-400 hover:text-white'
            }`}
          >
            <Rows3 className="h-3.5 w-3.5" />
            Unified
          </button>
        </div>
      </div>

      {/* react-diff-viewer-continued with safe fallback */}
      <div className="overflow-x-auto rounded-xl border border-zinc-800 bg-black text-xs">
        <DiffErrorBoundary
          fallback={
            <div className="grid grid-cols-1 divide-y divide-slate-800 md:grid-cols-2 md:divide-x md:divide-y-0 font-mono text-xs">
              <pre className="overflow-x-auto p-4 text-rose-300">{oldCode}</pre>
              <pre className="overflow-x-auto p-4 text-emerald-300">{newCode}</pre>
            </div>
          }
        >
          <ReactDiffViewer
            oldValue={oldCode}
            newValue={newCode}
            splitView={splitView}
            useDarkTheme
            styles={MONOCHROME_DIFF_STYLES}
            compareMethod={DiffMethod?.WORDS ?? ('diffWords' as DiffMethod)}
            leftTitle="Base Commit"
            rightTitle="Proposed Head (Live Patch Simulation)"
          />
        </DiffErrorBoundary>
      </div>

      {/* Line-Pinned Findings + Interactive Fix Simulator Toggles */}
      <div className="space-y-3">
        {findings.map((finding) => (
          <div
            key={finding.id}
            className={`rounded-xl border p-4 transition ${
              finding.applied
                ? 'border-white/50 bg-zinc-900'
                : 'border-zinc-800 bg-zinc-950'
            }`}
          >
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span
                    className={`rounded border px-1.5 py-0.5 font-mono text-[11px] font-semibold ${SEVERITY_BADGE[finding.severity]}`}
                  >
                    {finding.severity}
                  </span>
                  <span className="font-mono text-xs text-white">{finding.cweId}</span>
                  <span className="rounded border border-zinc-800 bg-black px-2 py-0.5 text-[11px] text-zinc-300">
                    {finding.owaspCategory}
                  </span>
                  {finding.criticVerified && (
                    <span className="inline-flex items-center gap-1 rounded border border-zinc-700 bg-zinc-900 px-1.5 py-0.5 text-[10px] font-medium text-zinc-200">
                      <Sparkles className="h-3 w-3" />
                      Critic Verified ({Math.round(finding.confidenceScore * 100)}%)
                    </span>
                  )}
                </div>

                <h3 className="text-sm font-semibold text-white">{finding.title}</h3>
                <p className="font-mono text-[11px] text-zinc-400">
                  {finding.filePath}:{finding.lineNumber}
                  {finding.enclosingSymbol ? ` in ${finding.enclosingSymbol}` : ''}
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={() => void handleCopyPatch(finding.id, finding.unifiedPatch)}
                  className="inline-flex items-center gap-1 rounded-lg border border-zinc-800 bg-black px-2.5 py-1.5 text-xs font-medium text-zinc-300 hover:border-zinc-600 hover:text-white"
                >
                  {copiedId === finding.id ? (
                    <>
                      <Check className="h-3.5 w-3.5 text-white" />
                      Copied
                    </>
                  ) : (
                    <>
                      <Copy className="h-3.5 w-3.5" />
                      Copy Patch
                    </>
                  )}
                </button>
                <button
                  type="button"
                  onClick={() => onToggleSimulatePatch(finding.id, !finding.applied)}
                  className={`inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold transition ${
                    finding.applied
                      ? 'border-white bg-white text-black hover:bg-zinc-200'
                      : 'border-zinc-700 bg-zinc-900 text-white hover:border-white'
                  }`}
                >
                  {finding.applied ? (
                    <>
                      <CheckCircle2 className="h-3.5 w-3.5" />
                      Patch Applied (-{finding.riskWeight} Risk)
                    </>
                  ) : (
                    <>
                      <Wand2 className="h-3.5 w-3.5" />
                      Preview &amp; Apply Patch (-{finding.riskWeight} Risk)
                    </>
                  )}
                </button>
              </div>
            </div>

            <p className="mt-2 text-xs leading-relaxed text-zinc-300">{finding.explanation}</p>
            {finding.criticNotes && (
              <p className="mt-1 text-[11px] italic text-zinc-500">
                Critic Note: {finding.criticNotes}
              </p>
            )}

            <pre className="mt-3 overflow-x-auto rounded-lg border border-zinc-800 bg-black p-3 font-mono text-[11px] text-zinc-200">
              <code>{finding.unifiedPatch}</code>
            </pre>
          </div>
        ))}
      </div>
    </div>
  );
};
