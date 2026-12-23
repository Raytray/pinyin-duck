import { describe, expect, it } from 'vitest';
import { mapInput, mapKeyDown, type KeyPress } from './keymap';

const press = (key: string, modifiers: Partial<KeyPress> = {}): KeyPress => ({
  key,
  ctrlKey: false,
  metaKey: false,
  altKey: false,
  shiftKey: false,
  ...modifiers,
});
const caret = { start: 0, end: 0 };
const idle = { composing: false, selection: caret };
const composing = { composing: true, selection: caret };

describe('mapKeyDown', () => {
  it('leaves plain digits, navigation and other shortcuts to the textarea', () => {
    expect(mapKeyDown(press('7'), idle)).toBeNull();
    expect(mapKeyDown(press('Tab'), idle)).toBeNull();
    expect(mapKeyDown(press('z', { ctrlKey: true }), composing)).toBeNull();
    expect(mapKeyDown(press('x', { metaKey: true }), idle)).toBeNull();
    expect(mapKeyDown(press('ArrowLeft'), idle)).toEqual({ effect: 'syncCaret' });
  });

  it('turns keys into actions while composing', () => {
    expect(mapKeyDown(press('3'), composing)?.action).toEqual({ type: 'digit', digit: 3 });
    expect(mapKeyDown(press(']'), composing)?.action).toEqual({ type: 'nextPage' });
    expect(mapKeyDown(press('ArrowUp'), composing)?.action).toEqual({ type: 'move', direction: 'prev' });
    expect(mapKeyDown(press('ArrowRight', { shiftKey: true }), composing)?.action).toEqual({
      type: 'wordCursor',
      direction: 'next',
    });
  });

  it('lets an apostrophe start no composition, and join one', () => {
    expect(mapKeyDown(press("'"), idle)).toBeNull();
    expect(mapKeyDown(press("'"), composing)?.action).toMatchObject({ type: 'letter', letter: "'" });
  });

  it('cancels on Ctrl+A and cuts a selection on Ctrl+X', () => {
    expect(mapKeyDown(press('a', { ctrlKey: true }), composing)).toEqual({
      action: { type: 'cancel' },
      effect: 'selectAll',
    });
    const selection = { start: 0, end: 2 };
    expect(mapKeyDown(press('x', { ctrlKey: true }), { composing: false, selection })).toEqual({
      action: { type: 'cut', selection },
      preventDefault: true,
      effect: 'copySelection',
    });
  });
});

describe('mapInput', () => {
  it('reports the new value and caret', () => {
    expect(mapInput({ value: '甲', selectionStart: 1 })).toEqual({ type: 'input', text: '甲', caret: 1 });
  });
});
