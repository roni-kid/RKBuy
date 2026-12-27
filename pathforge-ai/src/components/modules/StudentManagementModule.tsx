"use client";

import React, { useState } from "react";
import { Student } from "@/lib/types";
import {
  Users,
  GraduationCap,
  TrendingUp,
  AlertTriangle,
  Plus,
  Search,
  CheckCircle2,
  X,
} from "lucide-react";

interface Props {
  students: Student[];
  activeStudent: Student;
  onSelectStudent: (id: string) => void;
  onAddStudent: (student: Student) => void;
  onNavigate: (tab: string) => void;
}

export default function StudentManagementModule({
  students,
  activeStudent,
  onSelectStudent,
  onAddStudent,
  onNavigate,
}: Props) {
  const [query, setQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [showModal, setShowModal] = useState(false);

  const [newName, setNewName] = useState("");
  const [newEmail, setNewEmail] = useState("");
  const [newProgram, setNewProgram] = useState("B.Tech Computer Science (AI & ML)");
  const [newGpa, setNewGpa] = useState("8.0");
  const [newAttendance, setNewAttendance] = useState("85");
  const [newTargetRole, setNewTargetRole] = useState("AI / ML Engineer");
  const [newSkills, setNewSkills] = useState("Python, SQL, Git, React");

  const filtered = students.filter((s) => {
    const matchesQuery =
      s.name.toLowerCase().includes(query.toLowerCase()) ||
      s.program.toLowerCase().includes(query.toLowerCase()) ||
      s.targetRole.toLowerCase().includes(query.toLowerCase());
    const matchesStatus = statusFilter === "ALL" || s.status === statusFilter;
    return matchesQuery && matchesStatus;
  });

  const avgGpa = (students.reduce((sum, s) => sum + s.gpa, 0) / students.length).toFixed(2);
  const placementReadyCount = students.filter((s) => s.status === "Placement Ready").length;
  const atRiskCount = students.filter((s) => s.status === "Needs Attention").length;

  const handleCreate = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newName.trim()) return;
    const gpaVal = Math.min(10, Math.max(4, parseFloat(newGpa) || 7.5));
    const attVal = Math.min(100, Math.max(40, parseInt(newAttendance, 10) || 80));
    const skillsArr = newSkills
      .split(",")
      .map((s) => s.trim())
      .filter(Boolean);

    const status: Student["status"] =
      gpaVal >= 8.2 && attVal >= 85
        ? "Placement Ready"
        : gpaVal < 7.0 || attVal < 75
        ? "Needs Attention"
        : "On Track";

    const created: Student = {
      id: `STU-2026-00${students.length + 1}`,
      name: newName.trim(),
      email: newEmail.trim() || `${newName.toLowerCase().replace(/\s+/g, ".")}@campus.edu`,
      program: newProgram,
      semester: 6,
      gpa: gpaVal,
      attendance: attVal,
      assignmentsCompleted: Math.min(100, attVal + 2),
      weeklyCodingHours: 10,
      projectsCount: 2,
      internshipsCount: 0,
      targetRole: newTargetRole,
      skills: skillsArr.length ? skillsArr : ["Python", "SQL"],
      status,
      semesterHistory: [
        { semester: "Sem 1", gpa: Number(Math.max(5.5, gpaVal - 0.5).toFixed(1)), readiness: 40 },
        { semester: "Sem 2", gpa: Number(Math.max(5.8, gpaVal - 0.3).toFixed(1)), readiness: 52 },
        { semester: "Sem 3", gpa: Number(Math.max(6.0, gpaVal - 0.1).toFixed(1)), readiness: 65 },
        { semester: "Sem 4", gpa: gpaVal, readiness: status === "Placement Ready" ? 84 : 68 },
      ],
      resumeText: `${newName.trim()}\n${newProgram} | CGPA: ${gpaVal}/10\n\nSKILLS\n${skillsArr.join(", ")}\n\nPROJECTS\nAcademic Capstone\n- Built a prototype solution using ${skillsArr[0] || "Python"}.\n\nEDUCATION\n${newProgram}`,
    };

    onAddStudent(created);
    onSelectStudent(created.id);
    setShowModal(false);
    setNewName("");
    setNewEmail("");
  };

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-white">Smart Student Management</h1>
          <p className="text-sm text-slate-400 mt-1">
            Monitor cohort health, switch active student profiles, and launch AI diagnostics.
          </p>
        </div>
        <button
          onClick={() => setShowModal(true)}
          className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-medium transition cursor-pointer"
        >
          <Plus className="w-4 h-4" />
          Add Student
        </button>
      </div>

      {/* KPI Row */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center justify-between text-slate-400 text-xs font-medium uppercase">
            <span>Total Students</span>
            <Users className="w-4 h-4 text-indigo-400" />
          </div>
          <div className="text-3xl font-bold text-white mt-2">{students.length}</div>
          <div className="text-xs text-slate-400 mt-1">Active 2026 Cohort</div>
        </div>
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center justify-between text-slate-400 text-xs font-medium uppercase">
            <span>Average CGPA</span>
            <GraduationCap className="w-4 h-4 text-sky-400" />
          </div>
          <div className="text-3xl font-bold text-white mt-2">{avgGpa}</div>
          <div className="text-xs text-emerald-400 mt-1">+0.3 vs last semester</div>
        </div>
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center justify-between text-slate-400 text-xs font-medium uppercase">
            <span>Placement Ready</span>
            <TrendingUp className="w-4 h-4 text-emerald-400" />
          </div>
          <div className="text-3xl font-bold text-white mt-2">{placementReadyCount}</div>
          <div className="text-xs text-slate-400 mt-1">Readiness score ≥ 80%</div>
        </div>
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center justify-between text-slate-400 text-xs font-medium uppercase">
            <span>Needs Attention</span>
            <AlertTriangle className="w-4 h-4 text-amber-400" />
          </div>
          <div className="text-3xl font-bold text-white mt-2">{atRiskCount}</div>
          <div className="text-xs text-amber-400 mt-1">Early intervention flagged</div>
        </div>
      </div>

      {/* Active Student Quick Launch Banner */}
      <div className="rounded-2xl bg-gradient-to-r from-indigo-950/80 via-slate-900 to-slate-900 border border-indigo-500/30 p-5 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <div>
          <div className="text-xs font-semibold uppercase tracking-wider text-indigo-400">
            Active Student Workspace
          </div>
          <div className="text-lg font-bold text-white mt-1">
            {activeStudent.name}{" "}
            <span className="text-sm font-normal text-slate-400">
              ({activeStudent.id} • {activeStudent.program})
            </span>
          </div>
          <div className="flex flex-wrap gap-2 mt-2">
            {activeStudent.skills.map((skill) => (
              <span
                key={skill}
                className="px-2.5 py-0.5 text-xs rounded-full bg-indigo-500/15 text-indigo-300 border border-indigo-500/25"
              >
                {skill}
              </span>
            ))}
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            onClick={() => onNavigate("performance")}
            className="px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-xs font-medium text-white transition cursor-pointer"
          >
            Predict Performance
          </button>
          <button
            onClick={() => onNavigate("resume")}
            className="px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-xs font-medium text-white transition cursor-pointer"
          >
            Analyze Resume
          </button>
          <button
            onClick={() => onNavigate("careers")}
            className="px-3.5 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-medium text-white transition cursor-pointer"
          >
            Match Careers
          </button>
        </div>
      </div>

      {/* Search & Filter */}
      <div className="flex flex-col sm:flex-row gap-3">
        <div className="relative flex-1">
          <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search by student name, program, or target role..."
            className="w-full pl-10 pr-4 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-sm text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
          />
        </div>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="px-4 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-sm text-white focus:outline-none focus:border-indigo-500"
        >
          <option value="ALL">All Statuses</option>
          <option value="Placement Ready">Placement Ready</option>
          <option value="On Track">On Track</option>
          <option value="Needs Attention">Needs Attention</option>
        </select>
      </div>

      {/* Roster Table */}
      <div className="rounded-2xl bg-slate-900/80 border border-slate-800 overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-950/70 text-slate-400 text-xs uppercase">
              <tr>
                <th className="px-5 py-3.5">Student</th>
                <th className="px-5 py-3.5">Program</th>
                <th className="px-5 py-3.5">CGPA</th>
                <th className="px-5 py-3.5">Attendance</th>
                <th className="px-5 py-3.5">Target Role</th>
                <th className="px-5 py-3.5">Status</th>
                <th className="px-5 py-3.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/80">
              {filtered.map((student) => {
                const isSelected = student.id === activeStudent.id;
                return (
                  <tr
                    key={student.id}
                    className={`transition ${
                      isSelected ? "bg-indigo-500/10" : "hover:bg-slate-800/40"
                    }`}
                  >
                    <td className="px-5 py-4">
                      <div className="font-medium text-white flex items-center gap-2">
                        {student.name}
                        {isSelected && <CheckCircle2 className="w-4 h-4 text-indigo-400" />}
                      </div>
                      <div className="text-xs text-slate-400">{student.email}</div>
                    </td>
                    <td className="px-5 py-4 text-slate-300">{student.program}</td>
                    <td className="px-5 py-4 font-semibold text-white">{student.gpa.toFixed(1)}</td>
                    <td className="px-5 py-4 text-slate-300">{student.attendance}%</td>
                    <td className="px-5 py-4 text-slate-300">{student.targetRole}</td>
                    <td className="px-5 py-4">
                      <span
                        className={`inline-flex px-2.5 py-1 rounded-full text-xs font-medium ${
                          student.status === "Placement Ready"
                            ? "bg-emerald-500/15 text-emerald-300 border border-emerald-500/30"
                            : student.status === "On Track"
                            ? "bg-sky-500/15 text-sky-300 border border-sky-500/30"
                            : "bg-amber-500/15 text-amber-300 border border-amber-500/30"
                        }`}
                      >
                        {student.status}
                      </span>
                    </td>
                    <td className="px-5 py-4 text-right">
                      <button
                        onClick={() => onSelectStudent(student.id)}
                        className={`px-3 py-1.5 rounded-lg text-xs font-medium transition cursor-pointer ${
                          isSelected
                            ? "bg-indigo-600 text-white"
                            : "bg-slate-800 hover:bg-slate-700 text-slate-200"
                        }`}
                      >
                        {isSelected ? "Active" : "Select"}
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>

      {/* Add Student Modal */}
      {showModal && (
        <div className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-2xl bg-slate-900 border border-slate-700 p-6 shadow-2xl">
            <div className="flex items-center justify-between mb-4">
              <h2 className="text-lg font-bold text-white">Enroll New Student</h2>
              <button
                onClick={() => setShowModal(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-5 h-5" />
              </button>
            </div>
            <form onSubmit={handleCreate} className="space-y-4">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="text-xs text-slate-400">Full Name *</label>
                  <input
                    required
                    value={newName}
                    onChange={(e) => setNewName(e.target.value)}
                    placeholder="e.g. Meera Krishnan"
                    className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                  />
                </div>
                <div>
                  <label className="text-xs text-slate-400">Email</label>
                  <input
                    value={newEmail}
                    onChange={(e) => setNewEmail(e.target.value)}
                    placeholder="meera@campus.edu"
                    className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                  />
                </div>
              </div>
              <div>
                <label className="text-xs text-slate-400">Program</label>
                <input
                  value={newProgram}
                  onChange={(e) => setNewProgram(e.target.value)}
                  className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                />
              </div>
              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label className="text-xs text-slate-400">CGPA (0–10)</label>
                  <input
                    type="number"
                    step="0.1"
                    value={newGpa}
                    onChange={(e) => setNewGpa(e.target.value)}
                    className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                  />
                </div>
                <div>
                  <label className="text-xs text-slate-400">Attendance (%)</label>
                  <input
                    type="number"
                    value={newAttendance}
                    onChange={(e) => setNewAttendance(e.target.value)}
                    className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                  />
                </div>
                <div>
                  <label className="text-xs text-slate-400">Target Role</label>
                  <input
                    value={newTargetRole}
                    onChange={(e) => setNewTargetRole(e.target.value)}
                    className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                  />
                </div>
              </div>
              <div>
                <label className="text-xs text-slate-400">Skills (comma-separated)</label>
                <input
                  value={newSkills}
                  onChange={(e) => setNewSkills(e.target.value)}
                  className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShowModal(false)}
                  className="px-4 py-2 rounded-xl bg-slate-800 text-sm text-slate-300 cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-sm font-medium text-white cursor-pointer"
                >
                  Create Profile
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
