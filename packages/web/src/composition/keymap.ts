/** Turns what the learner does to the textarea into composition actions. */

import type { CompositionAction, Direction, TextSelection } from './reducer';

const PUNCTUATION_MAP: Record<string, string> = {
  ',': '，',
  '.': '。',
  '?': '？',
  '!': '！',
  ':': '：',
  ';': '；',
  '(': '（',
  ')': '）',
};

export interface KeyPress {
  key: string;
  ctrlKey: boolean;
  metaKey: boolean;
  altKey: boolean;
  shiftKey: boolean;
}

interface KeyContext {
  composing: boolean;
  selection: TextSelection;
}

/** What one key press asks for. */
interface KeyCommand {
  action?: CompositionAction;
  /** Keeps the browser from acting on the key too. */
  preventDefault?: boolean;
  /** Work only the textarea can do. */
  effect?: 'selectAll' | 'copySelection' | 'syncCaret';
}

const handled = (action?: CompositionAction): KeyCommand => ({ action, preventDefault: true });

const directionOf = (key: string): Direction =>
  key === 'ArrowRight' || key === 'ArrowDown' ? 'next' : 'prev';

/** The command for a key press, or null to leave it to the browser. */
export function mapKeyDown(press: KeyPress, { composing, selection }: KeyContext): KeyCommand | null {
  const { key } = press;
  const command = press.ctrlKey || press.metaKey;

  // Ctrl+A / Cmd+A selects all, cancelling any composition first.
  if (command && key.toLowerCase() === 'a') {
    return { action: composing ? { type: 'cancel' } : undefined, effect: 'selectAll' };
  }
  // Ctrl+X / Cmd+X cuts the selection.
  if (command && key.toLowerCase() === 'x' && !composing) {
    if (selection.start === selection.end) return null;
    return { ...handled({ type: 'cut', selection }), effect: 'copySelection' };
  }
  // Other Ctrl/Cmd/Alt shortcuts (e.g. Ctrl+Z, Ctrl+V, Ctrl+C) stay native.
  if (command || press.altKey) return null;

  if (key === 'Escape') return composing ? handled({ type: 'escape' }) : null;

  // Shift+←/→ moves the word cursor across the highlighted Sentence candidate's blocks.
  if (composing && press.shiftKey && (key === 'ArrowLeft' || key === 'ArrowRight')) {
    return handled({ type: 'wordCursor', direction: directionOf(key) });
  }

  // Tab toggles the Candidate detail of the highlighted candidate. While composing it
  // never moves focus out of the editor, even when there is nothing to show.
  if (key === 'Tab') return composing ? handled({ type: 'toggleDetail' }) : null;

  // While composing, Delete is left to the browser.
  if (key === 'Backspace') return handled({ type: 'backspace', selection });
  if (key === 'Delete' && !composing) return handled({ type: 'delete', selection });

  if (key === 'Enter') return handled({ type: 'enter', selection });
  if (key === ' ') return handled({ type: 'space', selection });

  // A digit is plain input unless composing.
  if (/^[0-9]$/.test(key)) {
    return composing ? handled({ type: 'digit', digit: Number(key) }) : null;
  }

  if (composing) {
    if (key === 'PageDown' || key === ']') return handled({ type: 'nextPage' });
    if (key === 'PageUp' || key === '[') return handled({ type: 'prevPage' });
    if (key.startsWith('Arrow')) return handled({ type: 'move', direction: directionOf(key) });
  } else if (['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End'].includes(key)) {
    // The textarea moves the caret itself; only remember where it went.
    return { effect: 'syncCaret' };
  }

  if (PUNCTUATION_MAP[key]) {
    return handled({ type: 'punctuation', mark: PUNCTUATION_MAP[key], selection });
  }

  // Letters compose pinyin. An apostrophe only joins a composition, as a syllable boundary;
  // outside one it is left to the textarea, so it can be typed into English text.
  if (/^[a-zA-Z]$/.test(key) || (composing && key === "'")) return handled({ type: 'letter', letter: key, selection });

  return null;
}

/**
 * The action for a change the textarea made itself (paste, drop, native deletion), which the
 * reducer ignores while composing.
 */
export function mapInput(textarea: { value: string; selectionStart: number | null }): CompositionAction {
  return { type: 'input', text: textarea.value, caret: textarea.selectionStart || 0 };
}
