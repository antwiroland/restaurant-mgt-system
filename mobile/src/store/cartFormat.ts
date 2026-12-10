import type { CartLine } from './cart';

/**
 * Cart format shared with the website (`PUT /cart`). The app keeps the website's checkout choices as they are.
 * Prices are display-only: orders are always re-priced by the server.
 */
export type StoredLine = {
  key: string;
  menuItemId: string;
  name: string;
  imageUrl?: string | null;
  unitPrice: number;
  quantity: number;
  notes?: string;
  modifierOptionIds: string[];
  modifierLabels: string[];
};
export type StoredCart = { v: 1; lines: StoredLine[]; checkout?: Record<string, unknown> };

export function toStored(lines: CartLine[], checkout?: Record<string, unknown>): StoredCart {
  return {
    v: 1,
    lines: lines.map((l) => ({
      key: l.key,
      menuItemId: l.item.id,
      name: l.item.name,
      imageUrl: l.item.imageUrl ?? null,
      unitPrice: Number(l.unitPrice ?? l.item.price) || 0,
      quantity: l.quantity,
      notes: l.notes,
      modifierOptionIds: l.modifierOptionIds ?? [],
      modifierLabels: l.modifierSummary ?? [],
    })),
    ...(checkout ? { checkout } : {}),
  };
}

export function fromStored(stored: Partial<StoredCart> | null | undefined): CartLine[] {
  if (!stored || !Array.isArray(stored.lines)) return [];
  return stored.lines
    .filter((l) => !!l && typeof l.menuItemId === 'string' && typeof l.name === 'string' && Number(l.quantity) > 0)
    .map((l) => {
      const optionIds = Array.isArray(l.modifierOptionIds) ? [...l.modifierOptionIds].sort() : [];
      return {
        // The app's own line identity, so adding the same dish again merges with the restored line.
        key: `${l.menuItemId}:${optionIds.join(',') || 'base'}`,
        item: {
          id: l.menuItemId,
          name: l.name,
          description: '',
          price: String(l.unitPrice ?? 0),
          imageUrl: l.imageUrl ?? undefined,
          available: true,
          categoryId: '',
        },
        quantity: Math.min(99, Math.floor(Number(l.quantity))),
        notes: l.notes,
        modifierOptionIds: optionIds.length ? optionIds : undefined,
        modifierSummary: Array.isArray(l.modifierLabels) && l.modifierLabels.length ? l.modifierLabels : undefined,
        unitPrice: String(l.unitPrice ?? 0),
      };
    });
}

