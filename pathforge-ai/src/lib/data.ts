import { AdmissionProgram, CareerRole, InterviewQuestion, Student } from "./types";

export const INITIAL_STUDENTS: Student[] = [
  {
    id: "STU-2026-001",
    name: "Aarav Sharma",
    email: "aarav.sharma@campus.edu",
    program: "B.Tech Computer Science (AI & ML)",
    semester: 6,
    gpa: 8.6,
    attendance: 91,
    assignmentsCompleted: 94,
    weeklyCodingHours: 14,
    projectsCount: 4,
    internshipsCount: 1,
    targetRole: "AI / ML Engineer",
    skills: ["Python", "PyTorch", "SQL", "Scikit-learn", "FastAPI", "Git", "Pandas", "Docker"],
    status: "Placement Ready",
    semesterHistory: [
      { semester: "Sem 1", gpa: 7.9, readiness: 42 },
      { semester: "Sem 2", gpa: 8.1, readiness: 50 },
      { semester: "Sem 3", gpa: 8.3, readiness: 61 },
      { semester: "Sem 4", gpa: 8.4, readiness: 70 },
      { semester: "Sem 5", gpa: 8.5, readiness: 79 },
      { semester: "Sem 6", gpa: 8.6, readiness: 87 },
    ],
    resumeText: `Aarav Sharma
B.Tech Computer Science (AI & ML) | CGPA: 8.6/10 | aarav.sharma@campus.edu | github.com/aarav-ml

SUMMARY
Final-year CS student specializing in Machine Learning and backend APIs with hands-on experience building NLP and computer vision prototypes.

SKILLS
Python, PyTorch, Scikit-learn, Pandas, SQL, FastAPI, Docker, Git, REST APIs

EXPERIENCE
ML Intern — FinPulse Analytics (May 2025 – Jul 2025)
- Built a credit risk classification model using XGBoost and Scikit-learn achieving 89% F1-score.
- Created FastAPI inference endpoints serving predictions under 120ms latency.

PROJECTS
Smart Campus Attendance Vision
- Made a face recognition attendance system using Python and OpenCV for 120 students.
Resume Keyword Matcher
- Developed an NLP script to match resumes against job descriptions.

EDUCATION
B.Tech in Computer Science & Engineering, 2022–2026`,
  },
  {
    id: "STU-2026-002",
    name: "Priya Nair",
    email: "priya.nair@campus.edu",
    program: "B.Tech Information Technology",
    semester: 6,
    gpa: 8.1,
    attendance: 86,
    assignmentsCompleted: 88,
    weeklyCodingHours: 11,
    projectsCount: 3,
    internshipsCount: 1,
    targetRole: "Full-Stack Developer",
    skills: ["TypeScript", "React", "Next.js", "Node.js", "PostgreSQL", "Tailwind CSS", "Git"],
    status: "On Track",
    semesterHistory: [
      { semester: "Sem 1", gpa: 7.6, readiness: 38 },
      { semester: "Sem 2", gpa: 7.8, readiness: 46 },
      { semester: "Sem 3", gpa: 7.9, readiness: 55 },
      { semester: "Sem 4", gpa: 8.0, readiness: 64 },
      { semester: "Sem 5", gpa: 8.0, readiness: 71 },
      { semester: "Sem 6", gpa: 8.1, readiness: 78 },
    ],
    resumeText: `Priya Nair
B.Tech Information Technology | CGPA: 8.1/10 | priya.nair@campus.edu

SKILLS
TypeScript, React, Next.js, Node.js, PostgreSQL, Tailwind CSS, Git, HTML, CSS

EXPERIENCE
Frontend Intern — CloudCart Labs (Jun 2025 – Aug 2025)
- Worked on the checkout page and fixed UI bugs.
- Improved page load performance by 28% using Next.js image optimization.

PROJECTS
Campus Event Hub
- Built a web app for college clubs to manage registrations using React and Node.js.

EDUCATION
B.Tech Information Technology, 2022–2026`,
  },
  {
    id: "STU-2026-003",
    name: "Rohan Verma",
    email: "rohan.verma@campus.edu",
    program: "B.Tech Data Science",
    semester: 5,
    gpa: 6.7,
    attendance: 68,
    assignmentsCompleted: 64,
    weeklyCodingHours: 5,
    projectsCount: 1,
    internshipsCount: 0,
    targetRole: "Data Scientist",
    skills: ["Python", "SQL", "Excel", "Pandas"],
    status: "Needs Attention",
    semesterHistory: [
      { semester: "Sem 1", gpa: 7.2, readiness: 35 },
      { semester: "Sem 2", gpa: 7.0, readiness: 38 },
      { semester: "Sem 3", gpa: 6.9, readiness: 41 },
      { semester: "Sem 4", gpa: 6.8, readiness: 43 },
      { semester: "Sem 5", gpa: 6.7, readiness: 45 },
    ],
    resumeText: `Rohan Verma
B.Tech Data Science | CGPA: 6.7/10

SKILLS
Python, SQL, Excel, Pandas

PROJECTS
Sales Dashboard
- Created charts for retail sales data in Excel and Python.

EDUCATION
B.Tech Data Science, 2023–2027`,
  },
  {
    id: "STU-2026-004",
    name: "Ananya Iyer",
    email: "ananya.iyer@campus.edu",
    program: "MCA (Cloud & DevOps)",
    semester: 4,
    gpa: 9.0,
    attendance: 95,
    assignmentsCompleted: 97,
    weeklyCodingHours: 16,
    projectsCount: 5,
    internshipsCount: 2,
    targetRole: "Cloud & DevOps Engineer",
    skills: ["AWS", "Docker", "Kubernetes", "Linux", "Terraform", "CI/CD", "Python", "Git"],
    status: "Placement Ready",
    semesterHistory: [
      { semester: "Sem 1", gpa: 8.6, readiness: 58 },
      { semester: "Sem 2", gpa: 8.8, readiness: 70 },
      { semester: "Sem 3", gpa: 8.9, readiness: 82 },
      { semester: "Sem 4", gpa: 9.0, readiness: 93 },
    ],
    resumeText: `Ananya Iyer
MCA Cloud & DevOps | CGPA: 9.0/10 | ananya.iyer@campus.edu

SUMMARY
Cloud & DevOps engineer with two internships automating Kubernetes deployments and Terraform infrastructure on AWS.

SKILLS
AWS, Docker, Kubernetes, Terraform, Linux, GitHub Actions, CI/CD, Python, Prometheus, Git

EXPERIENCE
DevOps Intern — ScaleGrid Systems (Jan 2026 – Apr 2026)
- Automated multi-environment AWS provisioning with Terraform, cutting setup time by 65%.
- Migrated 6 microservices to EKS with zero-downtime blue-green pipelines.

PROJECTS
Auto-Healing K8s Cluster Monitor
- Built Prometheus + Alertmanager observability stack with automated Slack remediation alerts.

EDUCATION
Master of Computer Applications (MCA), 2024–2026`,
  },
];

export const CAREER_ROLES: CareerRole[] = [
  {
    id: "ai-ml-engineer",
    title: "AI / ML Engineer",
    category: "AI & Data",
    avgSalaryINR: "₹12L – ₹28L / yr",
    demandGrowth: "+38% YoY",
    description: "Design, train, and deploy production machine learning and LLM-powered systems.",
    requiredSkills: ["Python", "PyTorch", "Scikit-learn", "SQL", "Docker", "FastAPI", "LLMs", "MLOps"],
    niceToHaveSkills: ["LangChain", "Vector DBs", "Kubernetes", "AWS"],
    topCompanies: ["Google", "Microsoft", "Flipkart", "Razorpay", "Sarvam AI"],
  },
  {
    id: "fullstack-developer",
    title: "Full-Stack Developer",
    category: "Software Engineering",
    avgSalaryINR: "₹9L – ₹22L / yr",
    demandGrowth: "+26% YoY",
    description: "Build end-to-end web applications from responsive frontends to scalable backend APIs.",
    requiredSkills: ["TypeScript", "React", "Next.js", "Node.js", "PostgreSQL", "REST APIs", "Git", "Docker"],
    niceToHaveSkills: ["Redis", "GraphQL", "Tailwind CSS", "CI/CD"],
    topCompanies: ["Atlassian", "Swiggy", "Zomato", "Freshworks", "Vercel"],
  },
  {
    id: "data-scientist",
    title: "Data Scientist",
    category: "AI & Data",
    avgSalaryINR: "₹10L – ₹24L / yr",
    demandGrowth: "+31% YoY",
    description: "Extract actionable insights, build predictive models, and guide business decisions with data.",
    requiredSkills: ["Python", "SQL", "Pandas", "Scikit-learn", "Statistics", "Data Visualization", "Machine Learning"],
    niceToHaveSkills: ["PyTorch", "Spark", "Tableau", "A/B Testing"],
    topCompanies: ["Amazon", "Uber", "Myntra", "PhonePe", "Fractal"],
  },
  {
    id: "cloud-devops-engineer",
    title: "Cloud & DevOps Engineer",
    category: "Cloud & DevOps",
    avgSalaryINR: "₹11L – ₹25L / yr",
    demandGrowth: "+29% YoY",
    description: "Architect resilient cloud infrastructure, CI/CD pipelines, and observable container platforms.",
    requiredSkills: ["AWS", "Docker", "Kubernetes", "Linux", "Terraform", "CI/CD", "Python", "Monitoring"],
    niceToHaveSkills: ["Go", "Ansible", "Security", "Helm"],
    topCompanies: ["AWS", "Cloudflare", "Zoho", "Postman", "CRED"],
  },
  {
    id: "backend-engineer",
    title: "Backend Systems Engineer",
    category: "Software Engineering",
    avgSalaryINR: "₹10L – ₹24L / yr",
    demandGrowth: "+24% YoY",
    description: "Design high-throughput distributed services, databases, and low-latency APIs.",
    requiredSkills: ["Node.js", "Python", "PostgreSQL", "Redis", "System Design", "Docker", "REST APIs", "Git"],
    niceToHaveSkills: ["Go", "Kafka", "Microservices", "Kubernetes"],
    topCompanies: ["Stripe", "Razorpay", "Paytm", "Meesho", "Groww"],
  },
  {
    id: "product-analyst",
    title: "Product & Business Analyst",
    category: "Product & Analytics",
    avgSalaryINR: "₹8L – ₹18L / yr",
    demandGrowth: "+22% YoY",
    description: "Bridge product strategy and analytics using SQL, experimentation, and KPI dashboards.",
    requiredSkills: ["SQL", "Excel", "Data Visualization", "Statistics", "Product Metrics", "Python", "A/B Testing"],
    niceToHaveSkills: ["Tableau", "Power BI", "Figma", "Communication"],
    topCompanies: ["Zerodha", "Nykaa", "MakeMyTrip", "Ola", "Deloitte"],
  },
];

export const ADMISSION_PROGRAMS: AdmissionProgram[] = [
  {
    id: "btech-ai-ml",
    name: "B.Tech in Computer Science (AI & ML)",
    degree: "Undergraduate (4 Years)",
    duration: "8 Semesters",
    minPercentage: 75,
    minEntrancePercentile: 80,
    annualFeeINR: "₹1,85,000 / year",
    seats: 120,
    highlights: ["Dedicated GPU AI Lab", "Industry Capstone with Mentors", "94% Placement Record"],
  },
  {
    id: "btech-data-science",
    name: "B.Tech in Data Science & Analytics",
    degree: "Undergraduate (4 Years)",
    duration: "8 Semesters",
    minPercentage: 70,
    minEntrancePercentile: 75,
    annualFeeINR: "₹1,70,000 / year",
    seats: 90,
    highlights: ["Real-world Kaggle & Enterprise Datasets", "Cloud Analytics Credits", "91% Placement Record"],
  },
  {
    id: "mca-cloud-ai",
    name: "MCA in Cloud Computing & Applied AI",
    degree: "Postgraduate (2 Years)",
    duration: "4 Semesters",
    minPercentage: 65,
    minEntrancePercentile: 70,
    annualFeeINR: "₹1,45,000 / year",
    seats: 60,
    highlights: ["6-Month Mandatory Industry Internship", "AWS & Docker Certification Track", "96% Placement Record"],
  },
  {
    id: "pg-diploma-genai",
    name: "PG Diploma in Generative AI & MLOps",
    degree: "Postgraduate Diploma (1 Year)",
    duration: "2 Semesters",
    minPercentage: 60,
    minEntrancePercentile: 60,
    annualFeeINR: "₹1,10,000 / year",
    seats: 45,
    highlights: ["Weekend + Live Lab Hybrid Mode", "Production RAG & Agentic Systems", "Career Acceleration Bootcamp"],
  },
];

export const INTERVIEW_QUESTIONS: InterviewQuestion[] = [
  {
    id: "q-ml-1",
    role: "AI / ML Engineer",
    type: "Technical",
    difficulty: "Medium",
    question: "How do you prevent overfitting in a neural network or tree-based model, and how do you verify your fix worked?",
    keyPoints: ["regularization", "dropout", "cross-validation", "validation loss", "early stopping", "data augmentation"],
    modelAnswer:
      "I diagnose overfitting by comparing training vs. validation loss/metrics across folds. For tree models, I tune max_depth, min_samples_leaf, and L1/L2 regularization. For neural networks, I apply dropout, weight decay, data augmentation, and early stopping. I verify improvement using k-fold cross-validation and an untouched holdout test set.",
  },
  {
    id: "q-ml-2",
    role: "AI / ML Engineer",
    type: "System Design",
    difficulty: "Hard",
    question: "Design a Retrieval-Augmented Generation (RAG) system for a university portal. How would you reduce hallucinations and latency?",
    keyPoints: ["chunking", "embeddings", "vector database", "reranking", "citations", "caching", "evaluation"],
    modelAnswer:
      "I would ingest documents with semantic chunking and metadata tags, embed them into a vector database, and use hybrid search (BM25 + dense vectors) with a cross-encoder reranker. To reduce hallucinations, I enforce grounded prompting with mandatory source citations and confidence thresholds. For latency, I add semantic caching and streaming responses.",
  },
  {
    id: "q-fs-1",
    role: "Full-Stack Developer",
    type: "Technical",
    difficulty: "Medium",
    question: "Explain how you would optimize a slow React/Next.js dashboard that fetches data from multiple APIs.",
    keyPoints: ["parallel", "caching", "server components", "pagination", "memoization", "bundle size"],
    modelAnswer:
      "First, I eliminate request waterfalls by fetching independent endpoints in parallel with Promise.all or React Server Components. Next, I introduce caching/revalidation, paginate large tables, lazy-load heavy chart bundles, and profile re-renders with React DevTools before applying targeted memoization.",
  },
  {
    id: "q-ds-1",
    role: "Data Scientist",
    type: "Technical",
    difficulty: "Medium",
    question: "Your classification model has 96% accuracy on an imbalanced fraud dataset, yet stakeholders say it is failing. Why, and what metrics should you use?",
    keyPoints: ["imbalanced", "precision", "recall", "f1", "pr-auc", "smote", "threshold"],
    modelAnswer:
      "Accuracy is misleading on imbalanced classes—predicting 'not fraud' 96% of the time still gives 96% accuracy while catching zero fraud. I would evaluate Precision, Recall, F1-score, and PR-AUC, tune the decision threshold based on business cost, and address imbalance via class weights or SMOTE.",
  },
  {
    id: "q-devops-1",
    role: "Cloud & DevOps Engineer",
    type: "System Design",
    difficulty: "Medium",
    question: "How would you implement zero-downtime deployments for a containerized microservice on Kubernetes?",
    keyPoints: ["rolling update", "readiness probe", "liveness probe", "graceful shutdown", "blue-green", "rollback"],
    modelAnswer:
      "I configure Kubernetes RollingUpdate with maxUnavailable: 0, define accurate readiness and liveness probes so traffic only routes to healthy pods, handle SIGTERM for graceful connection draining, and automate canary or blue-green rollouts with instant rollback on error-rate spikes.",
  },
  {
    id: "q-beh-1",
    role: "General / Behavioral",
    type: "Behavioral",
    difficulty: "Easy",
    question: "Tell me about a time you faced a tight deadline or technical blocker on a project. How did you resolve it?",
    keyPoints: ["situation", "task", "action", "result", "impact", "trade-off", "communication"],
    modelAnswer:
      "Using the STAR format: describe the specific Situation and Task, explain the concrete Actions you took (scoping MVP, debugging systematically, communicating trade-offs early), and close with a measurable Result (e.g., shipped on time with 99% test pass rate).",
  },
];
