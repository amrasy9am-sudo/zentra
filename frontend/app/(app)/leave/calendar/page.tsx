import { redirect } from "next/navigation";

/** The team calendar became part of the main calendar. */
export default function LeaveCalendar() {
  redirect("/calendar");
}
