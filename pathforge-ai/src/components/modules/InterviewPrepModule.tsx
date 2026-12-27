"use client";

import React, { useState } from "react";
import { INTERVIEW_QUESTIONS } from "@/lib/data";
import { InterviewEvaluation } from "@/lib/types";
import { MessageSquareCode, Sparkles, CheckCircle2, AlertCircle } from "lucide-react";

export default function InterviewPrepModule() {
  const [selectedId, setSelectedId] = useState(INTERVIEW_QUESTIONS[0].id);
  const [answer, setAnswer] = useState("");
  const [evaluation, setEvaluation] = useState<InterviewEvaluation | null>(null);
  const [loading, setLoading] = useState(false);

  const currentQuestion =
    INTERVIEW_QUESTIONS.find((q) => q.id === selectedId) || INTERVIEW_QUESTIONS[0];

  const handleEvaluate = async () => {
    if (!answer.trim()) return;
    setLoading(true);
    try {
      const res = await fetch("/api/interview", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ questionId: selectedId, answer }),
      });
      const data = await res.json();
      setEvaluation(data);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">AI Interview Preparation Assistant</h1>
        <p className="text-sm text-slate-400 mt-1">
          Practice role-specific technical, system design, and behavioral interviews with instant 4-axis rubric feedback.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Question Selector */}
        <div className="lg:col-span-4 rounded-2xl bg-slate-900/80 border border-slate-800 p-4 space-y-2.5">
          <div className="text-xs font-semibold uppercase text-slate-400 px-1 mb-2">
            Question Bank ({INTERVIEW_QUESTIONS.length})
          </div>
          {INTERVIEW_QUESTIONS.map((q) => {
            const active = q.id === selectedId;
            return (
              <button
                key={q.id}
                onClick={() => {
                  setSelectedId(q.id);
                  setEvaluation(null);
                  setAnswer("");
                }}
                className={`w-full text-left p-3 rounded-xl border transition cursor-pointer ${
                  active
                    ? "bg-indigo-500/15 border-indigo-500/40 text-white"
                    : "bg-slate-950/60 border-slate-800/80 text-slate-300 hover:bg-slate-800/60"
                }`}
              >
                <div className="flex items-center justify-between text-[11px] mb-1">
                  <span className="text-indigo-400 font-medium">{q.role}</span>
                  <span className="px-2 py-0.5 rounded-full bg-slate-800 text-slate-300">
                    {q.difficulty}
                  </span>
                </div>
                <div className="text-xs line-clamp-2 leading-relaxed">{q.question}</div>
              </button>
            );
          })}
        </div>

        {/* Active Interview Workspace */}
        <div className="lg:col-span-8 space-y-5">
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5 space-y-4">
            <div className="flex items-center gap-2 text-xs">
              <MessageSquareCode className="w-4 h-4 text-indigo-400" />
              <span className="text-indigo-400 font-semibold">{currentQuestion.role}</span>
              <span className="text-slate-600">•</span>
              <span className="text-slate-400">{currentQuestion.type}</span>
              <span className="text-slate-600">•</span>
              <span className="text-slate-400">{currentQuestion.difficulty}</span>
            </div>

            <h2 className="text-lg font-bold text-white leading-snug">
              {currentQuestion.question}
            </h2>

            <textarea
              rows={6}
              value={answer}
              onChange={(e) => setAnswer(e.target.value)}
              placeholder="Type your structured answer here (tip: explain approach, trade-offs, and metrics)..."
              className="w-full p-4 rounded-xl bg-slate-950 border border-slate-800 text-sm text-slate-200 leading-relaxed focus:outline-none focus:border-indigo-500"
            />

            <div className="flex items-center justify-between gap-3">
              <button
                type="button"
                onClick={() => setAnswer(currentQuestion.modelAnswer)}
                className="text-xs text-slate-400 hover:text-indigo-300 underline cursor-pointer"
              >
                Fill sample strong answer
              </button>
              <button
                onClick={handleEvaluate}
                disabled={loading || !answer.trim()}
                className="px-5 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-medium inline-flex items-center gap-2 transition cursor-pointer disabled:opacity-50"
              >
                <Sparkles className="w-4 h-4" />
                {loading ? "Evaluating..." : "Evaluate Answer"}
              </button>
            </div>
          </div>

          {evaluation && (
            <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5 space-y-5">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-slate-800 pb-4">
                <div>
                  <div className="text-xs uppercase text-slate-400">Overall Interview Score</div>
                  <div className="text-3xl font-bold text-indigo-400 mt-1">
                    {evaluation.overallScore} / 100
                  </div>
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                  {[
                    { label: "Technical", val: evaluation.rubric.technicalDepth },
                    { label: "Clarity", val: evaluation.rubric.clarity },
                    { label: "Structure", val: evaluation.rubric.structure },
                    { label: "Relevance", val: evaluation.rubric.relevance },
                  ].map((r) => (
                    <div
                      key={r.label}
                      className="px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-center"
                    >
                      <div className="text-sm font-bold text-white">{r.val}</div>
                      <div className="text-[11px] text-slate-400">{r.label}</div>
                    </div>
                  ))}
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div className="space-y-2">
                  <div className="text-xs font-semibold text-emerald-400 flex items-center gap-1.5">
                    <CheckCircle2 className="w-4 h-4" /> Strengths
                  </div>
                  <ul className="space-y-1.5 text-xs text-slate-300">
                    {evaluation.strengths.map((s, i) => (
                      <li key={i}>• {s}</li>
                    ))}
                  </ul>
                </div>
                <div className="space-y-2">
                  <div className="text-xs font-semibold text-amber-400 flex items-center gap-1.5">
                    <AlertCircle className="w-4 h-4" /> Areas to Improve
                  </div>
                  <ul className="space-y-1.5 text-xs text-slate-300">
                    {evaluation.improvements.map((s, i) => (
                      <li key={i}>• {s}</li>
                    ))}
                  </ul>
                </div>
              </div>

              <div className="p-4 rounded-xl bg-slate-950/80 border border-slate-800">
                <div className="text-xs font-semibold text-indigo-400 mb-1">
                  Reference Model Answer
                </div>
                <p className="text-xs text-slate-300 leading-relaxed">{evaluation.modelAnswer}</p>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
