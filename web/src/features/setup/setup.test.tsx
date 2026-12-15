import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, test, vi } from "vitest";
import { EMPTY_SETUP, SetupForm, toSetupPayload, validateSetup } from "@/features/setup/SetupForm";
import type { SetupStatus } from "@/lib/apiClient";

const initial: SetupStatus = { setupRequired: true, mode: "INITIAL", tokenConfigured: false };
const recovery: SetupStatus = { setupRequired: true, mode: "RECOVERY", tokenConfigured: true };

const valid = {
  ...EMPTY_SETUP, token: "tok", name: "Ama", phone: "+233 20 000 0001", password: "Str0ngPassword", confirm: "Str0ngPassword",
  restaurantName: "Kenvo", branchCode: "osu", branchName: "Osu",
};

describe("first-administrator setup", () => {
  test("givenValidFields_whenValidating_thenNoErrors", () => {
    expect(validateSetup(valid, "INITIAL")).toEqual({});
  });

  test("givenWeakPasswordOrMismatch_whenValidating_thenErrors", () => {
    const errors = validateSetup({ ...valid, password: "short", confirm: "other" }, "INITIAL");
    expect(errors.password).toBeDefined();
    expect(errors.confirm).toBeDefined();
  });

  test("givenRecovery_whenNoRestaurantName_thenStillValid", () => {
    expect(validateSetup({ ...valid, restaurantName: "" }, "RECOVERY")).toEqual({});
    expect(validateSetup({ ...valid, restaurantName: "" }, "INITIAL").restaurantName).toBeDefined();
  });

  test("givenFields_whenBuildingPayload_thenPhoneCompactedAndBranchUppercased", () => {
    const payload = toSetupPayload(valid);
    expect(payload.admin.phone).toBe("+233200000001");
    expect(payload.branch).toEqual({ code: "OSU", name: "Osu" });
    expect(payload.admin.email).toBeUndefined();
  });

  test("givenEmptyForm_whenSubmitting_thenErrorsShownAndNothingSent", async () => {
    const onSubmit = vi.fn();
    render(<SetupForm status={initial} onSubmit={onSubmit} />);
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));
    expect(onSubmit).not.toHaveBeenCalled();
    expect(screen.getByText("Enter the setup token")).toBeInTheDocument();
  });

  test("givenFilledForm_whenSubmitting_thenTokenAndPayloadSent", async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined);
    render(<SetupForm status={initial} onSubmit={onSubmit} />);
    await userEvent.type(screen.getByLabelText("Setup token"), "tok-123");
    await userEvent.type(screen.getByLabelText("Full name"), "Ama Owner");
    await userEvent.type(screen.getByLabelText("Phone number (used to sign in)"), "+233200000001");
    await userEvent.type(screen.getByLabelText("Password"), "Str0ngPassword");
    await userEvent.type(screen.getByLabelText("Confirm password"), "Str0ngPassword");
    await userEvent.type(screen.getByLabelText("Restaurant name"), "Kenvo");
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));
    expect(onSubmit).toHaveBeenCalledWith("tok-123", expect.objectContaining({
      admin: expect.objectContaining({ name: "Ama Owner", phone: "+233200000001" }),
      restaurant: expect.objectContaining({ name: "Kenvo", currency: "GHS" }),
    }));
  });

  test("givenServerRefuses_whenSubmitting_thenMessageShown", async () => {
    const onSubmit = vi.fn().mockRejectedValue(new Error("The setup token is not valid"));
    render(<SetupForm status={recovery} onSubmit={onSubmit} />);
    expect(screen.queryByLabelText("Restaurant name")).toBeNull();
    expect(screen.getByText(/SETUP_TOKEN value configured/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Setup token"), "x");
    await userEvent.type(screen.getByLabelText("Full name"), "Ama");
    await userEvent.type(screen.getByLabelText("Phone number (used to sign in)"), "+233200000001");
    await userEvent.type(screen.getByLabelText("Password"), "Str0ngPassword");
    await userEvent.type(screen.getByLabelText("Confirm password"), "Str0ngPassword");
    await userEvent.click(screen.getByRole("button", { name: "Create recovery administrator" }));
    expect(await screen.findByText("The setup token is not valid")).toBeInTheDocument();
  });
});
