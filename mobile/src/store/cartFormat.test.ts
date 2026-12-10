import { describe, expect, it } from 'vitest';
import { fromStored, toStored } from './cartFormat';

describe('cart format shared with the website', () => {
  const line = {
    key: 'm1:o1,o2',
    item: { id: 'm1', name: 'Jollof', description: '', price: '40.00', available: true, categoryId: 'c' },
    quantity: 2,
    notes: 'no pepper',
    modifierOptionIds: ['o1', 'o2'],
    modifierSummary: ['Large', 'Extra chicken'],
    unitPrice: '55.50',
  };

  it('writes the website line shape', () => {
    expect(toStored([line]).lines[0]).toEqual({
      key: 'm1:o1,o2',
      menuItemId: 'm1',
      name: 'Jollof',
      imageUrl: null,
      unitPrice: 55.5,
      quantity: 2,
      notes: 'no pepper',
      modifierOptionIds: ['o1', 'o2'],
      modifierLabels: ['Large', 'Extra chicken'],
    });
  });

  it('keeps the website checkout choices untouched', () => {
    expect(toStored([], { type: 'DELIVERY' }).checkout).toEqual({ type: 'DELIVERY' });
  });

  it('reads website lines back into app lines and drops junk', () => {
    const lines = fromStored({
      v: 1,
      lines: [
        { key: 'web-key', menuItemId: 'm1', name: 'Jollof', unitPrice: 55.5, quantity: 2, modifierOptionIds: ['o2', 'o1'], modifierLabels: ['Large'] },
        { key: 'x', menuItemId: 'm2', name: 'Bad', unitPrice: 1, quantity: 0, modifierOptionIds: [], modifierLabels: [] },
      ],
    });
    expect(lines).toHaveLength(1);
    expect(lines[0].key).toBe('m1:o1,o2');
    expect(lines[0].unitPrice).toBe('55.5');
    expect(lines[0].modifierSummary).toEqual(['Large']);
    expect(fromStored(null)).toEqual([]);
  });
});
