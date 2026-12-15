import { redirect } from "next/navigation";

/** The restaurant profile moved to Settings > General. */
export default function RestaurantProfilePage() {
  redirect("/settings/general");
}
