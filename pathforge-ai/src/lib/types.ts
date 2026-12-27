export interface Student {
  id: string;
  name: string;
  email: string;
  program: string;
  semester: number;
  gpa: number; // out of 10
  attendance: number; // percentage
  assignmentsCompleted: number; // percentage
  weeklyCodingHours: number;
  projectsCount: number;
  internshipsCount: number;
  targetRole: string;
  skills: string[];
  resumeText: string;
  status: "On Track" | "Needs Attention" | "Placement Ready";
  semesterHistory: { semester: string; gpa: number; readiness: number }[];
}

export interface CareerRole {
  id: string;
  title: string;
  category: "AI & Data" | "Software Engineering" | "Cloud & DevOps" | "Product & Analytics";
  avgSalaryINR: string;
  demandGrowth: string;
  description: string;
  requiredSkills: string[];
  niceToHaveSkills: string[];
  topCompanies: string[];
}

export interface PerformancePredictionInput {
  gpa: number;
  attendance: number;
  assignmentsCompleted: number;
  weeklyCodingHours: number;
  projectsCount: number;
  internshipsCount: number;
  skillsCount: number;
}

export interface PerformancePredictionResult {
  predictedFinalGpa: number;
  placementReadiness: number; // 0-100
  riskLevel: "Low" | "Moderate" | "High";
  tier: "Placement Ready" | "On Track" | "Needs Attention";
  factors: { name: string; impact: number; score: number }[];
  recommendations: string[];
  engine: "hybrid-ml" | "llm-enhanced";
}

export interface ResumeAnalysisResult {
  atsScore: number;
  wordCount: number;
  detectedSkills: string[];
  matchedSkills: string[];
  missingSkills: string[];
  sectionAudit: {
    section: string;
    present: boolean;
    score: number;
    feedback: string;
  }[];
  bulletRewrites: {
    original: string;
    improved: string;
    reason: string;
  }[];
  summary: string;
  engine: "hybrid-nlp" | "llm-enhanced";
}

export interface CareerMatchResult {
  role: CareerRole;
  fitScore: number;
  matchedSkills: string[];
  missingSkills: string[];
  estimatedWeeksToReady: number;
}

export interface LearningMilestone {
  week: number;
  title: string;
  focusSkill: string;
  objectives: string[];
  projectTask: string;
  resources: { title: string; type: "Course" | "Docs" | "Practice" | "Project"; duration: string }[];
  completed?: boolean;
}

export interface LearningPathResult {
  targetRole: string;
  totalWeeks: number;
  missingSkills: string[];
  milestones: LearningMilestone[];
  engine: "hybrid-planner" | "llm-enhanced";
}

export interface InterviewQuestion {
  id: string;
  role: string;
  type: "Technical" | "Behavioral" | "System Design";
  difficulty: "Easy" | "Medium" | "Hard";
  question: string;
  keyPoints: string[];
  modelAnswer: string;
}

export interface InterviewEvaluation {
  overallScore: number;
  rubric: {
    clarity: number;
    technicalDepth: number;
    structure: number;
    relevance: number;
  };
  strengths: string[];
  improvements: string[];
  coveredPoints: string[];
  missedPoints: string[];
  modelAnswer: string;
  engine: "hybrid-evaluator" | "llm-enhanced";
}

export interface AdmissionProgram {
  id: string;
  name: string;
  degree: string;
  duration: string;
  minPercentage: number;
  minEntrancePercentile: number;
  annualFeeINR: string;
  seats: number;
  highlights: string[];
}
