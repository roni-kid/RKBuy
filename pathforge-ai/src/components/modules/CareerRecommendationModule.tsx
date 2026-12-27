"use client";

import React, { useEffect, useState } from "react";
import { CareerMatchResult, Student } from "@/lib/types";
import { Compass, ArrowRight, Plus, X, TrendingUp, Building2 } from "lucide-react";

interface Props {
  student: Student;
  onStartLearningPath: (roleTitle: string) => void;
}

export default function CareerRecommendationModule({ student, onStartLearningPath }: Props) {
  const [skills, setSkills] = useState<string[]>(student.skills);
  const [skillInput, setSkillInput] = useState("");
  const [matches, setMatches] = useState<CareerMatchResult[]>([]);

  useEffect(() => {
    setSkills(student.skills);
  }, [student]);

  useEffect(() => {
    fetch("/api/careers", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ skills }),
    })
      .then((r) => r.json())
      .then((data) => setMatches(data.matches || []))
      .catch(() => {});
  }, [skills]);

  const addSkill = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = skillInput.trim();
    if (!trimmed || skills.some((s) => s.toLowerCase() === trimmed.toLowerCase())) return;
    setSkills((prev) => [...prev, trimmed]);
    setSkillInput("");
  };

  const removeSkill = (skill: string) => {
    setSkills((prev) => prev.filter((s) => s !== skill));
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">Career Recommendation Engine</h1>
        <p className="text-sm text-slate-400 mt-1">
          Skill-overlap similarity engine matching <span className="text-indigo-400">{student.name}</span> to high-growth tech & analytics careers.
        </p>
      </div>

      {/* Interactive Skill Chips */}
      <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5 space-y-3">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <Compass className="w-4 h-4 text-indigo-400" />
            <h2 className="text-sm font-semibold text-white">Active Skill Profile ({skills.length})</h2>
          </div>
          <form onSubmit={addSkill} className="flex gap-2">
            <input
              value={skillInput}
              onChange={(e) => setSkillInput(e.target.value)}
              placeholder="Add a skill (e.g. Kubernetes, LLMs)..."
              className="px-3 py-1.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
            />
            <button
              type="submit"
              className="px-3 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-medium text-white inline-flex items-center gap-1 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" /> Add
            </button>
          </form>
        </div>

        <div className="flex flex-wrap gap-2">
          {skills.map((skill) => (
            <span
              key={skill}
              className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs bg-indigo-500/15 text-indigo-300 border border-indigo-500/25"
            >
              {skill}
              <button onClick={() => removeSkill(skill)} className="hover:text-white cursor-pointer">
                <X className="w-3 h-3" />
              </button>
            </span>
          ))}
        </div>
      </div>

      {/* Career Cards */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
        {matches.map((m) => (
          <div
            key={m.role.id}
            className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5 flex flex-col justify-between gap-4 hover:border-indigo-500/40 transition"
          >
            <div className="space-y-3">
              <div className="flex items-start justify-between gap-3">
                <div>
                  <span className="text-[11px] uppercase tracking-wider text-indigo-400 font-semibold">
                    {m.role.category}
                  </span>
                  <h3 className="text-lg font-bold text-white mt-0.5">{m.role.title}</h3>
                </div>
                <div className="px-3 py-1.5 rounded-xl bg-indigo-500/15 border border-indigo-500/30 text-center shrink-0">
                  <div className="text-lg font-bold text-indigo-300">{m.fitScore}%</div>
                  <div className="text-[10px] text-slate-400 uppercase">Fit</div>
                </div>
              </div>

              <p className="text-xs text-slate-400 leading-relaxed">{m.role.description}</p>

              <div className="flex flex-wrap items-center gap-4 text-xs text-slate-300">
                <span className="font-semibold text-emerald-400">{m.role.avgSalaryINR}</span>
                <span className="inline-flex items-center gap-1 text-sky-400">
                  <TrendingUp className="w-3.5 h-3.5" /> {m.role.demandGrowth}
                </span>
                <span className="text-slate-400">~{m.estimatedWeeksToReady} wks to ready</span>
              </div>

              <div className="space-y-2 pt-1">
                <div className="text-[11px] text-slate-400">
                  Matched ({m.matchedSkills.length}/{m.role.requiredSkills.length}):
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {m.matchedSkills.map((s) => (
                    <span
                      key={s}
                      className="px-2 py-0.5 rounded-md text-[11px] bg-emerald-500/15 text-emerald-300"
                    >
                      {s}
                    </span>
                  ))}
                  {m.missingSkills.map((s) => (
                    <span
                      key={s}
                      className="px-2 py-0.5 rounded-md text-[11px] bg-slate-800 text-slate-400 border border-slate-700"
                    >
                      Missing: {s}
                    </span>
                  ))}
                </div>
              </div>
            </div>

            <div className="pt-3 border-t border-slate-800 flex items-center justify-between gap-2">
              <div className="flex items-center gap-1.5 text-[11px] text-slate-400 truncate">
                <Building2 className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">{m.role.topCompanies.slice(0, 3).join(", ")}</span>
              </div>
              <button
                onClick={() => onStartLearningPath(m.role.title)}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-medium text-white shrink-0 transition cursor-pointer"
              >
                Build Roadmap <ArrowRight className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
