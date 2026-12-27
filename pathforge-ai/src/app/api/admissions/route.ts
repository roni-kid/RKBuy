import { NextResponse } from "next/server";
import { ADMISSION_PROGRAMS } from "@/lib/data";
import { generateWithLLM } from "@/lib/llm";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const { message = "", percentage, entrancePercentile, programId } = body;

    // Eligibility check mode
    if (typeof percentage === "number" && typeof entrancePercentile === "number") {
      const targetProgram =
        ADMISSION_PROGRAMS.find((p) => p.id === programId) || ADMISSION_PROGRAMS[0];
      const eligible =
        percentage >= targetProgram.minPercentage &&
        entrancePercentile >= targetProgram.minEntrancePercentile;

      let scholarship = "Standard Admission (0% tuition waiver)";
      if (percentage >= 90 && entrancePercentile >= 92) {
        scholarship = "Merit Excellence Scholarship — 50% Tuition Waiver";
      } else if (percentage >= 82 && entrancePercentile >= 85) {
        scholarship = "Dean's Honors Scholarship — 25% Tuition Waiver";
      } else if (eligible) {
        scholarship = "Early-Bird Innovation Grant — 10% Tuition Waiver";
      }

      const alternatives = ADMISSION_PROGRAMS.filter(
        (p) => percentage >= p.minPercentage && entrancePercentile >= p.minEntrancePercentile
      ).map((p) => p.name);

      return NextResponse.json({
        program: targetProgram.name,
        eligible,
        scholarship,
        alternatives,
        summary: eligible
          ? `Congratulations! You meet all criteria for ${targetProgram.name} (${targetProgram.annualFeeINR}) and qualify for: ${scholarship}.`
          : `You are slightly below the direct cutoff for ${targetProgram.name} (requires ${targetProgram.minPercentage}% academics & ${targetProgram.minEntrancePercentile}th percentile). ${
              alternatives.length > 0
                ? `You are immediately eligible for: ${alternatives.join(", ")}.`
                : "Consider our Foundation Bridge Track or retaking the entrance assessment."
            }`,
      });
    }

    // Conversational AI Admission Counselor mode
    const contextSummary = ADMISSION_PROGRAMS.map(
      (p) =>
        `${p.name} (${p.degree}, min ${p.minPercentage}% marks, min ${p.minEntrancePercentile} percentile, fee ${p.annualFeeINR}, seats ${p.seats})`
    ).join("; ");

    const llmReply = await generateWithLLM(
      `You are PathForge AI Admission Assistant for a modern tech university. Answer concisely and helpfully using these programs: ${contextSummary}. Scholarships: 50% for >=90% & >=92 percentile, 25% for >=82% & >=85 percentile, 10% early bird.`,
      message
    );

    if (llmReply) {
      return NextResponse.json({ reply: llmReply, engine: "llm-enhanced" });
    }

    const q = String(message).toLowerCase();
    let reply =
      "I can help you with program eligibility, fees, scholarships, entrance cutoffs, and placement statistics. Try asking about B.Tech AI & ML, MCA Cloud & AI, or scholarship tiers!";

    if (q.includes("scholarship") || q.includes("waiver") || q.includes("financial")) {
      reply =
        "We offer three merit scholarships: (1) Merit Excellence — 50% tuition waiver (90%+ academics & 92+ percentile), (2) Dean's Honors — 25% waiver (82%+ & 85+ percentile), and (3) Early-Bird Innovation Grant — 10% waiver for eligible early applicants.";
    } else if (q.includes("fee") || q.includes("cost") || q.includes("tuition")) {
      reply =
        "Annual tuition fees are: B.Tech AI & ML (₹1,85,000/yr), B.Tech Data Science (₹1,70,000/yr), MCA Cloud & Applied AI (₹1,45,000/yr), and PG Diploma in GenAI & MLOps (₹1,10,000/yr). Merit scholarships can reduce this by up to 50%.";
    } else if (q.includes("placement") || q.includes("job") || q.includes("salary")) {
      reply =
        "Placement records across our flagship tracks range from 91% to 96%, with graduates placed in AI/ML Engineering, Full-Stack Development, Data Science, and Cloud/DevOps roles at top tech companies.";
    } else if (q.includes("ai") || q.includes("ml") || q.includes("b.tech") || q.includes("eligibility")) {
      reply =
        "B.Tech in Computer Science (AI & ML) requires at least 75% in 12th/qualifying exams and an 80+ entrance percentile. It features a dedicated GPU AI Lab, industry capstone, and 120 seats. Use the Eligibility Checker on the right for an instant decision!";
    } else if (q.includes("mca") || q.includes("pg") || q.includes("diploma")) {
      reply =
        "For postgraduates, we offer MCA in Cloud Computing & Applied AI (2 years, min 65% & 70 percentile, ₹1,45,000/yr) with a mandatory 6-month internship, and the 1-year PG Diploma in Generative AI & MLOps (min 60% & 60 percentile).";
    }

    return NextResponse.json({ reply, engine: "hybrid-counselor" });
  } catch {
    return NextResponse.json({ error: "Invalid request payload" }, { status: 400 });
  }
}
