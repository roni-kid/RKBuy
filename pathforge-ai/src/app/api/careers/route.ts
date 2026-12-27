import { NextResponse } from "next/server";
import { recommendCareers } from "@/lib/ml-engine";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const skills: string[] = Array.isArray(body.skills) ? body.skills : [];
    const matches = recommendCareers(skills);
    return NextResponse.json({ matches });
  } catch {
    return NextResponse.json({ error: "Failed to compute career matches" }, { status: 400 });
  }
}
