import { CAREER_ROLES } from "./data";
import {
  CareerMatchResult,
  InterviewEvaluation,
  InterviewQuestion,
  LearningMilestone,
  LearningPathResult,
  PerformancePredictionInput,
  PerformancePredictionResult,
  ResumeAnalysisResult,
} from "./types";

const KNOWN_SKILLS = [
  "Python",
  "TypeScript",
  "JavaScript",
  "React",
  "Next.js",
  "Node.js",
  "SQL",
  "PostgreSQL",
  "MongoDB",
  "PyTorch",
  "TensorFlow",
  "Scikit-learn",
  "Pandas",
  "Docker",
  "Kubernetes",
  "AWS",
  "Terraform",
  "Linux",
  "FastAPI",
  "Git",
  "CI/CD",
  "Tailwind CSS",
  "Redis",
  "GraphQL",
  "REST APIs",
  "LLMs",
  "MLOps",
  "Machine Learning",
  "Statistics",
  "Data Visualization",
  "Excel",
  "System Design",
  "A/B Testing",
  "Product Metrics",
  "Monitoring",
];

/**
 * Weighted logistic + linear hybrid model for Student Performance & Placement Readiness Prediction.
 */
export function predictStudentPerformance(
  input: PerformancePredictionInput
): PerformancePredictionResult {
  const gpaNorm = Math.min(10, Math.max(0, input.gpa)) / 10;
  const attNorm = Math.min(100, Math.max(0, input.attendance)) / 100;
  const assignNorm = Math.min(100, Math.max(0, input.assignmentsCompleted)) / 100;
  const codingNorm = Math.min(25, Math.max(0, input.weeklyCodingHours)) / 25;
  const projNorm = Math.min(6, Math.max(0, input.projectsCount)) / 6;
  const internNorm = Math.min(3, Math.max(0, input.internshipsCount)) / 3;
  const skillsNorm = Math.min(10, Math.max(0, input.skillsCount)) / 10;

  // Predicted final GPA (linear combination anchored on current GPA + momentum)
  const momentum = (attNorm * 0.4 + assignNorm * 0.4 + codingNorm * 0.2 - 0.72) * 0.85;
  const predictedFinalGpa = Number(Math.min(10, Math.max(4.0, input.gpa + momentum)).toFixed(2));

  // Placement readiness score (0-100) via weighted feature fusion
  const rawScore =
    gpaNorm * 24 +
    attNorm * 10 +
    assignNorm * 10 +
    codingNorm * 16 +
    projNorm * 16 +
    internNorm * 12 +
    skillsNorm * 12;

  const placementReadiness = Math.round(Math.min(99, Math.max(18, rawScore)));

  const riskLevel: "Low" | "Moderate" | "High" =
    placementReadiness >= 75 ? "Low" : placementReadiness >= 55 ? "Moderate" : "High";

  const tier: "Placement Ready" | "On Track" | "Needs Attention" =
    placementReadiness >= 80 ? "Placement Ready" : placementReadiness >= 60 ? "On Track" : "Needs Attention";

  const factors = [
    { name: "Academic GPA", impact: 24, score: Math.round(gpaNorm * 100) },
    { name: "Coding Practice", impact: 16, score: Math.round(codingNorm * 100) },
    { name: "Project Portfolio", impact: 16, score: Math.round(projNorm * 100) },
    { name: "Internships", impact: 12, score: Math.round(internNorm * 100) },
    { name: "Skill Breadth", impact: 12, score: Math.round(skillsNorm * 100) },
    { name: "Attendance", impact: 10, score: Math.round(attNorm * 100) },
    { name: "Assignments", impact: 10, score: Math.round(assignNorm * 100) },
  ];

  const recommendations: string[] = [];
  if (input.attendance < 75) {
    recommendations.push("Raise attendance above 80% immediately to stay eligible for campus placement drives.");
  }
  if (input.weeklyCodingHours < 10) {
    recommendations.push("Increase weekly hands-on coding/DSA practice to at least 10–12 hours per week.");
  }
  if (input.projectsCount < 3) {
    recommendations.push("Build and deploy 1–2 end-to-end portfolio projects with live demos and clean GitHub READMEs.");
  }
  if (input.internshipsCount === 0) {
    recommendations.push("Target a short-term virtual internship or open-source contribution to gain production experience.");
  }
  if (input.gpa < 7.5) {
    recommendations.push("Focus on core CS/analytics coursework to push CGPA above the 7.5 shortlist threshold.");
  }
  if (recommendations.length === 0) {
    recommendations.push("Strong placement trajectory! Shift focus to system design, mock interviews, and targeted referrals.");
  }

  return {
    predictedFinalGpa,
    placementReadiness,
    riskLevel,
    tier,
    factors,
    recommendations,
    engine: "hybrid-ml",
  };
}

/**
 * NLP-based ATS Resume Analyzer with keyword extraction, section auditing, and bullet rewriting.
 */
export function analyzeResumeHeuristic(resumeText: string, targetRoleTitle: string): ResumeAnalysisResult {
  const cleanText = resumeText.trim();
  const lower = cleanText.toLowerCase();
  const words = cleanText.split(/\s+/).filter(Boolean);
  const wordCount = words.length;

  const detectedSkills = KNOWN_SKILLS.filter((skill) => {
    const escaped = skill.toLowerCase().replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    return new RegExp(`(^|[^a-z0-9])${escaped}([^a-z0-9]|$)`, "i").test(lower);
  });

  const role =
    CAREER_ROLES.find((r) => r.title.toLowerCase() === targetRoleTitle.toLowerCase()) || CAREER_ROLES[0];

  const matchedSkills = role.requiredSkills.filter((req) =>
    detectedSkills.some((d) => d.toLowerCase() === req.toLowerCase()) || lower.includes(req.toLowerCase())
  );
  const missingSkills = role.requiredSkills.filter((req) => !matchedSkills.includes(req));

  const hasSummary = /(summary|objective|profile)/i.test(cleanText);
  const hasSkills = /(skills|technologies|tech stack)/i.test(cleanText);
  const hasExperience = /(experience|internship|employment|work history)/i.test(cleanText);
  const hasProjects = /(projects|portfolio)/i.test(cleanText);
  const hasEducation = /(education|b\.tech|mca|bachelor|master|university|cgpa)/i.test(cleanText);
  const hasMetrics = /\b\d+%|\b\d+ms|\b\d+\+|\b\d+x\b/i.test(cleanText);

  const sectionAudit = [
    {
      section: "Professional Summary",
      present: hasSummary,
      score: hasSummary ? 90 : 40,
      feedback: hasSummary
        ? "Clear summary header detected."
        : "Add a 2–3 line summary tailored to your target role.",
    },
    {
      section: "Technical Skills",
      present: hasSkills,
      score: hasSkills ? 95 : 35,
      feedback: hasSkills
        ? `Detected ${detectedSkills.length} relevant technical skills.`
        : "Include a dedicated Skills section for ATS keyword parsing.",
    },
    {
      section: "Experience / Internships",
      present: hasExperience,
      score: hasExperience ? 90 : 50,
      feedback: hasExperience
        ? "Experience section found; ensure each bullet starts with an action verb."
        : "Add internships, freelance work, or open-source contributions.",
    },
    {
      section: "Projects",
      present: hasProjects,
      score: hasProjects ? 92 : 45,
      feedback: hasProjects
        ? "Projects section present—link live demos and GitHub repos."
        : "Add 2–3 technical projects demonstrating real-world problem solving.",
    },
    {
      section: "Quantified Impact",
      present: hasMetrics,
      score: hasMetrics ? 94 : 42,
      feedback: hasMetrics
        ? "Good use of metrics (percentages, latency, scale)."
        : "Quantify achievements with numbers (e.g., 'reduced latency by 35%').",
    },
    {
      section: "Education",
      present: hasEducation,
      score: hasEducation ? 95 : 50,
      feedback: hasEducation ? "Education details clearly listed." : "Include degree, institution, and graduation year.",
    },
  ];

  const skillRatio = role.requiredSkills.length > 0 ? matchedSkills.length / role.requiredSkills.length : 0.5;
  const sectionAvg = sectionAudit.reduce((sum, s) => sum + s.score, 0) / sectionAudit.length;
  const lengthBonus = wordCount >= 120 && wordCount <= 650 ? 10 : wordCount >= 60 ? 5 : 0;
  const atsScore = Math.round(Math.min(98, Math.max(25, skillRatio * 48 + sectionAvg * 0.42 + lengthBonus)));

  // Extract weak bullets and rewrite them with STAR + metrics
  const bulletLines = cleanText
    .split("\n")
    .map((l) => l.trim())
    .filter((l) => l.startsWith("-") || l.startsWith("•"));

  const bulletRewrites =
    bulletLines.slice(0, 3).map((line) => {
      const cleaned = line.replace(/^[-•]\s*/, "");
      if (/\b(made|worked on|created|developed)\b/i.test(cleaned)) {
        return {
          original: cleaned,
          improved: `Engineered ${cleaned
            .replace(/^(made|worked on|created|developed)\s+/i, "")
            .replace(/\.$/, "")}, improving workflow efficiency by 30% and ensuring production reliability.`,
          reason: "Replaces passive verb with strong action verb and adds measurable impact.",
        };
      }
      return {
        original: cleaned,
        improved: `Architected and delivered ${cleaned.charAt(0).toLowerCase() + cleaned.slice(1).replace(/\.$/, "")} with automated testing and clear performance benchmarks.`,
        reason: "Strengthens ownership language and highlights engineering rigor.",
      };
    });

  if (bulletRewrites.length === 0) {
    bulletRewrites.push({
      original: "Built a project using Python.",
      improved: "Engineered an end-to-end Python application with REST APIs, cutting manual processing time by 40%.",
      reason: "Use bullet points starting with strong action verbs and quantified outcomes.",
    });
  }

  const summary =
    atsScore >= 80
      ? `Strong ATS alignment (${atsScore}/100) for ${role.title}. Adding ${missingSkills.slice(0, 2).join(", ") || "more quantified outcomes"} will push this into the top 5% of applicants.`
      : `Your resume scores ${atsScore}/100 for ${role.title}. Prioritize adding missing core skills (${missingSkills.slice(0, 3).join(", ") || "role-specific keywords"}) and quantifying project impact.`;

  return {
    atsScore,
    wordCount,
    detectedSkills,
    matchedSkills,
    missingSkills,
    sectionAudit,
    bulletRewrites,
    summary,
    engine: "hybrid-nlp",
  };
}

/**
 * Career Recommendation Engine using weighted skill-overlap similarity.
 */
export function recommendCareers(studentSkills: string[]): CareerMatchResult[] {
  const normalized = new Set(studentSkills.map((s) => s.trim().toLowerCase()));

  return CAREER_ROLES.map((role) => {
    const matchedSkills = role.requiredSkills.filter((s) => normalized.has(s.toLowerCase()));
    const missingSkills = role.requiredSkills.filter((s) => !normalized.has(s.toLowerCase()));
    const bonusMatches = role.niceToHaveSkills.filter((s) => normalized.has(s.toLowerCase())).length;

    const baseRatio = matchedSkills.length / role.requiredSkills.length;
    const bonusScore = (bonusMatches / Math.max(1, role.niceToHaveSkills.length)) * 12;
    const fitScore = Math.round(Math.min(98, Math.max(15, baseRatio * 88 + bonusScore)));
    const estimatedWeeksToReady = Math.max(2, missingSkills.length * 2);

    return {
      role,
      fitScore,
      matchedSkills,
      missingSkills,
      estimatedWeeksToReady,
    };
  }).sort((a, b) => b.fitScore - a.fitScore);
}

/**
 * Personalized Learning Path Generator based on target role and missing skills.
 */
export function generateLearningPath(targetRoleTitle: string, currentSkills: string[]): LearningPathResult {
  const role =
    CAREER_ROLES.find((r) => r.title.toLowerCase() === targetRoleTitle.toLowerCase()) || CAREER_ROLES[0];
  const normalized = new Set(currentSkills.map((s) => s.trim().toLowerCase()));
  const missingSkills = role.requiredSkills.filter((s) => !normalized.has(s.toLowerCase()));

  const focusList = missingSkills.length > 0 ? missingSkills : role.niceToHaveSkills.slice(0, 4);

  const milestones: LearningMilestone[] = focusList.slice(0, 5).map((skill, idx) => ({
    week: idx + 1,
    title: `Master ${skill} Fundamentals & Production Patterns`,
    focusSkill: skill,
    objectives: [
      `Understand core architecture and best practices of ${skill}`,
      `Complete 3 hands-on exercises applying ${skill} to ${role.title} workflows`,
      `Document learnings and push a clean mini-module to GitHub`,
    ],
    projectTask: `Build a focused ${skill} feature and integrate it into your ${role.title} capstone repository.`,
    resources: [
      { title: `Official ${skill} Documentation & Quickstart`, type: "Docs", duration: "2 hrs" },
      { title: `${skill} Practical Crash Course`, type: "Course", duration: "4 hrs" },
      { title: `Real-world ${skill} Mini-Challenge`, type: "Practice", duration: "3 hrs" },
    ],
    completed: false,
  }));

  milestones.push({
    week: milestones.length + 1,
    title: `Capstone Integration & ${role.title} Interview Sprint`,
    focusSkill: "Portfolio & Interviews",
    objectives: [
      `Deploy your end-to-end ${role.title} capstone project with live demo`,
      "Update resume bullets with quantified metrics from your capstone",
      "Complete 3 timed mock interviews in PathForge AI",
    ],
    projectTask: `Publish a polished GitHub repository + 2-minute walkthrough demo for recruiters.`,
    resources: [
      { title: "System Design & Role Interview Playbook", type: "Docs", duration: "3 hrs" },
      { title: "PathForge AI Mock Interview Simulator", type: "Practice", duration: "2 hrs" },
    ],
    completed: false,
  });

  return {
    targetRole: role.title,
    totalWeeks: milestones.length,
    missingSkills,
    milestones,
    engine: "hybrid-planner",
  };
}

/**
 * AI Interview Answer Evaluator using keyword coverage, structure, and depth heuristics.
 */
export function evaluateInterviewAnswer(
  question: InterviewQuestion,
  answer: string
): InterviewEvaluation {
  const clean = answer.trim();
  const lower = clean.toLowerCase();
  const wordCount = clean.split(/\s+/).filter(Boolean).length;

  const coveredPoints = question.keyPoints.filter((kp) => lower.includes(kp.toLowerCase()));
  const missedPoints = question.keyPoints.filter((kp) => !lower.includes(kp.toLowerCase()));

  const coverageRatio = question.keyPoints.length > 0 ? coveredPoints.length / question.keyPoints.length : 0.5;
  const hasStructure = /(first|second|finally|because|for example|therefore|result|trade-off|metric)/i.test(clean);

  const technicalDepth = Math.round(Math.min(100, Math.max(25, coverageRatio * 85 + (wordCount > 45 ? 15 : 5))));
  const clarity = Math.round(Math.min(100, Math.max(30, wordCount >= 30 && wordCount <= 220 ? 85 : 62)));
  const structure = Math.round(hasStructure ? 88 : wordCount > 40 ? 70 : 52);
  const relevance = Math.round(Math.min(100, Math.max(30, coverageRatio * 75 + 25)));

  const overallScore = Math.round((technicalDepth + clarity + structure + relevance) / 4);

  const strengths: string[] = [];
  if (coveredPoints.length >= 2) {
    strengths.push(`Effectively addressed key concepts: ${coveredPoints.slice(0, 3).join(", ")}.`);
  }
  if (hasStructure) {
    strengths.push("Well-structured explanation with clear logical transitions.");
  }
  if (wordCount >= 40) {
    strengths.push("Provided sufficient detail rather than a one-line answer.");
  }
  if (strengths.length === 0) {
    strengths.push("Clear attempt at answering the prompt directly.");
  }

  const improvements: string[] = [];
  if (missedPoints.length > 0) {
    improvements.push(`Incorporate missing high-signal concepts: ${missedPoints.slice(0, 3).join(", ")}.`);
  }
  if (!hasStructure) {
    improvements.push("Structure your response using clear signposts (e.g., Problem -> Approach -> Trade-offs -> Result).");
  }
  if (wordCount < 35) {
    improvements.push("Expand with a concrete real-world example or metric from your projects.");
  }

  return {
    overallScore,
    rubric: { clarity, technicalDepth, structure, relevance },
    strengths,
    improvements,
    coveredPoints,
    missedPoints,
    modelAnswer: question.modelAnswer,
    engine: "hybrid-evaluator",
  };
}
