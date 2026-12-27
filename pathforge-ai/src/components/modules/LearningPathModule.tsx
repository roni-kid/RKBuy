"use client";

import React, { useEffect, useState } from "react";
import { CAREER_ROLES } from "@/lib/data";
import { LearningPathResult, Student } from "@/lib/types";
import { Map, CheckCircle2, Circle, BookOpen, Sparkles } from "lucide-react";

interface Props {
  student: Student;
  initialTargetRole?: string;
}

export default function LearningPathModule({ student, initialTargetRole }: Props) {
  const [targetRole, setTargetRole] = useState(initialTargetRole || student.targetRole);
  const [plan, setPlan] = useState<LearningPathResult | null>(null);
  const [completedWeeks, setCompletedWeeks] = useState<Record<number, boolean>>({});
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    setTargetRole(initialTargetRole || student.targetRole);
  }, [initialTargetRole, student.targetRole]);

  const fetchPlan = async (role: string) => {
    setLoading(true);
    try {
      const res = await fetch("/api/learning-path", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ targetRole: role, currentSkills: student.skills }),
      });
      const data = await res.json();
      setPlan(data);
      setCompletedWeeks({});
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchPlan(targetRole);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetRole, student.id]);

  const toggleWeek = (week: number) => {
    setCompletedWeeks((prev) => ({ ...prev, [week]: !prev[week] }));
  };

  const completedCount = Object.values(completedWeeks).filter(Boolean).length;
  const totalWeeks = plan?.milestones.length || 1;
  const progressPct = Math.round((completedCount / totalWeeks) * 100);

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-white">Personalized Learning Path Generator</h1>
          <p className="text-sm text-slate-400 mt-1">
            Week-by-week upskilling roadmap dynamically generated from{" "}
            <span className="text-indigo-400">{student.name}</span>&apos;s skill gaps.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <select
            value={targetRole}
            onChange={(e) => setTargetRole(e.target.value)}
            className="px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-sm text-white"
          >
            {CAREER_ROLES.map((r) => (
              <option key={r.id} value={r.title}>
                {r.title}
              </option>
            ))}
          </select>
          <button
            onClick={() => fetchPlan(targetRole)}
            disabled={loading}
            className="px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-sm font-medium text-white inline-flex items-center gap-1.5 cursor-pointer"
          >
            <Sparkles className="w-4 h-4" />
            Regenerate
          </button>
        </div>
      </div>

      {/* Progress Bar */}
      {plan && (
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center justify-between text-sm mb-2">
            <div className="flex items-center gap-2 font-semibold text-white">
              <Map className="w-4 h-4 text-indigo-400" />
              {plan.targetRole} — {plan.totalWeeks}-Week Roadmap
            </div>
            <span className="text-indigo-400 font-semibold">
              {completedCount}/{totalWeeks} weeks ({progressPct}%)
            </span>
          </div>
          <div className="w-full h-2.5 rounded-full bg-slate-800 overflow-hidden">
            <div
              className="h-full bg-gradient-to-r from-indigo-500 to-sky-400 transition-all duration-300"
              style={{ width: `${progressPct}%` }}
            />
          </div>
        </div>
      )}

      {/* Milestones */}
      <div className="space-y-4">
        {plan?.milestones.map((m) => {
          const done = !!completedWeeks[m.week];
          return (
            <div
              key={m.week}
              className={`rounded-2xl border p-5 transition ${
                done
                  ? "bg-emerald-950/20 border-emerald-500/30"
                  : "bg-slate-900/80 border-slate-800"
              }`}
            >
              <div className="flex items-start justify-between gap-4">
                <div className="flex items-start gap-3">
                  <button
                    onClick={() => toggleWeek(m.week)}
                    className="mt-0.5 text-indigo-400 hover:text-indigo-300 cursor-pointer"
                    title="Mark week complete"
                  >
                    {done ? (
                      <CheckCircle2 className="w-5 h-5 text-emerald-400" />
                    ) : (
                      <Circle className="w-5 h-5 text-slate-500" />
                    )}
                  </button>
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="px-2.5 py-0.5 rounded-full text-[11px] font-semibold bg-indigo-500/15 text-indigo-300">
                        Week {m.week}
                      </span>
                      <span className="px-2.5 py-0.5 rounded-full text-[11px] bg-slate-800 text-slate-300">
                        Focus: {m.focusSkill}
                      </span>
                    </div>
                    <h3 className="text-base font-bold text-white mt-1.5">{m.title}</h3>
                  </div>
                </div>
              </div>

              <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 mt-4 pl-8">
                <div className="lg:col-span-7 space-y-2">
                  <div className="text-xs font-semibold text-slate-400 uppercase">Objectives</div>
                  <ul className="space-y-1 text-xs text-slate-300">
                    {m.objectives.map((obj, idx) => (
                      <li key={idx}>• {obj}</li>
                    ))}
                  </ul>
                  <div className="mt-2 p-3 rounded-xl bg-slate-950/70 border border-slate-800 text-xs text-sky-300">
                    <span className="font-semibold text-white">Hands-On Milestone: </span>
                    {m.projectTask}
                  </div>
                </div>

                <div className="lg:col-span-5 space-y-2">
                  <div className="text-xs font-semibold text-slate-400 uppercase flex items-center gap-1.5">
                    <BookOpen className="w-3.5 h-3.5" /> Curated Resources
                  </div>
                  <div className="space-y-2">
                    {m.resources.map((res, idx) => (
                      <div
                        key={idx}
                        className="p-2.5 rounded-xl bg-slate-950/70 border border-slate-800/80 flex items-center justify-between gap-2 text-xs"
                      >
                        <span className="text-slate-200">{res.title}</span>
                        <span className="text-[11px] text-slate-400 whitespace-nowrap">
                          {res.type} • {res.duration}
                        </span>
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
