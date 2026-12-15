import { apiRequest, type StaffSession, type StockMovementRecord } from "@/lib/apiClient";

// Mirrors com.restaurantmanager.core.kitchen and the kitchen receipts in core.inventory.

export const KITCHEN = {
  VIEW_ORDERS: "kitchen.orders.view",
  UPDATE_ORDERS: "kitchen.orders.update",
  MANAGE_DISPLAY: "kitchen.display.manage",
  RECEIVE_ITEMS: "kitchen.items.receive",
  VIEW_STOCK: "kitchen.stock.view",
} as const;

export type KitchenAccess = { role: string | null; permissions: string[] };
export type KitchenPermissionView = { code: string; description: string; chefDefault: boolean; managerDefault: boolean };
export type KitchenGrants = { userId: string; name: string; role: string; branchName: string | null; grantedPermissions: string[] };
export type KitchenReceipt = { movement: StockMovementRecord; ingredientId: string; ingredientName: string; unit: string | null };

const auth = (s: StaffSession) => ({ token: s.accessToken });

export const getKitchenAccess = (s: StaffSession) => apiRequest<KitchenAccess>("/kitchen/me/access", auth(s));
export const getKitchenPermissions = (s: StaffSession) => apiRequest<KitchenPermissionView[]>("/kitchen/access/permissions", auth(s));
export const getKitchenGrants = (s: StaffSession) => apiRequest<KitchenGrants[]>("/kitchen/access/grants", auth(s));
export const saveKitchenGrants = (s: StaffSession, userId: string, permissions: string[]) =>
  apiRequest<KitchenGrants>(`/kitchen/access/grants/${userId}`, { token: s.accessToken, method: "PUT", body: { permissions } });

export function getKitchenReceipts(s: StaffSession, filters: { branchId?: string; from?: string; to?: string } = {}) {
  const query = new URLSearchParams();
  if (filters.branchId) query.set("branchId", filters.branchId);
  if (filters.from) query.set("from", filters.from);
  if (filters.to) query.set("to", filters.to);
  const qs = query.toString();
  return apiRequest<KitchenReceipt[]>(`/inventory/receipts${qs ? `?${qs}` : ""}`, auth(s));
}
