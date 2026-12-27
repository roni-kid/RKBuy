import { NextResponse } from "next/server";
import { predictStudentPerformance } from "@/lib/ml-engine";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const result = predictStudentPerformance({
      gpa: Number(body.gpa ?? 7.5),
      attendance: Number(body.attendance ?? 80),
      assignmentsCompleted: Number(body.assignmentsCompleted ?? 80),
      weeklyCodingHours: Number(body.weeklyCodingHours ?? 8),
      projectsCount: Number(body.projectsCount ?? 2),
      internshipsCount: Number(body.internshipsCount ?? 0),
      skillsCount: Number(body.skillsCount ?? 5),
    });
    return NextResponse.json(result);
  } catch {
    return NextResponse.json({ error: "Failed to run performance prediction" }, { status: 400 });
  }
}
