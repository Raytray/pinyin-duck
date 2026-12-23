import React, { useEffect, useState } from 'react';
import { CandidatePopup } from './CandidatePopup';
import type { PinyinDuck } from '../hooks/usePinyinDuck';

interface EditorProps {
  committedText: string;
  compositionBuffer: string;
  textareaRef: React.RefObject<HTMLTextAreaElement | null>;
  textarea: PinyinDuck['textarea'];
  dictionary: PinyinDuck['dictionary'];
  popup: PinyinDuck['popup'];
}

export const Editor: React.FC<EditorProps> = ({
  committedText,
  compositionBuffer,
  textareaRef,
  textarea,
  dictionary,
  popup,
}) => {
  const { insertPos, caretRestore } = textarea;
  const { status: dictionaryStatus, downloadProgress, entryCount } = dictionary;
  const isComposing = compositionBuffer.length > 0;
  const [isFocused, setIsFocused] = useState<boolean>(true);

  // Auto-focus on mount. `isFocused` already starts out `true`, so there is nothing
  // to set here -- assigning it again would just be a no-op re-render bailout.
  useEffect(() => {
    textareaRef.current?.focus();
  }, [textareaRef]);

  // Restore cursor position after state changes (deleting, inserting, committing)
  useEffect(() => {
    if (caretRestore && textareaRef.current) {
      // A position past the end is clamped by the textarea itself.
      textareaRef.current.setSelectionRange(caretRestore.position, caretRestore.position);
    }
  }, [caretRestore, textareaRef]);

  // Mirrors the caret into `insertPos` on every event that can move it.
  //
  // This runs while composing too, and deliberately so: a composition freezes
  // `insertPos` at the caret it started from, and if the user moves the caret
  // mid-composition -- with a click, an arrow key, Home/End -- the commit lands
  // at the position they have *left* rather than the one they are looking at.
  const handleTextareaSelectOrClick = () => {
    if (textareaRef.current) {
      textarea.onCaretMove(textareaRef.current.selectionStart);
    }
  };

  const handleContainerClick = () => {
    textareaRef.current?.focus();
    setIsFocused(true);
  };

  // Slices of committed text around active composition
  const committedBefore = committedText.slice(0, insertPos);
  const committedAfter = committedText.slice(insertPos);

  return (
    <div
      className={`editor-container ${isFocused ? 'focused' : ''}`}
      onClick={handleContainerClick}
    >
      <div className="editor-surface">
        {/* Empty state: prominent blinking cursor indicating editor is ready */}
        {committedText === '' && !isComposing && (
          <div className="empty-placeholder-layer" aria-hidden="true">
            {isFocused && <span className="active-blinking-cursor" />}
            <span className="placeholder-text">
              Start typing Pinyin here (e.g. "nihao", "shi4", "ta1", "zhongguo")...
            </span>
          </div>
        )}

        {/* Visual composition layer: active when composing */}
        {isComposing && (
          <div className="text-display composition-active" aria-hidden="true">
            <span className="text-segment">{committedBefore}</span>
            <span className="composition-marker">
              <span className="composition-underline">{compositionBuffer}</span>
              <span className="composition-caret" />
            </span>
            <span className="text-segment">{committedAfter}</span>
          </div>
        )}

        {/* Real interactive textarea: always captures input, selection, Ctrl+A, Backspace */}
        <textarea
          ref={textareaRef}
          className={`editor-textarea ${isComposing ? 'composing' : ''}`}
          value={committedText}
          onChange={textarea.onChange}
          onKeyDown={textarea.onKeyDown}
          onSelect={handleTextareaSelectOrClick}
          onClick={handleTextareaSelectOrClick}
          onKeyUp={handleTextareaSelectOrClick}
          onFocus={() => setIsFocused(true)}
          onBlur={() => setIsFocused(false)}
          autoComplete="off"
          autoCorrect="off"
          autoCapitalize="off"
          spellCheck="false"
          aria-label="Pinyin composition input"
        />

        {/* Floating Candidate Popup tethered directly below composition */}
        {isComposing && (
          <div className="candidate-anchor">
            <CandidatePopup
              {...popup}
              compositionBuffer={compositionBuffer}
              dictionaryStatus={dictionaryStatus}
            />
          </div>
        )}
      </div>

      <div className="editor-statusbar">
        <span className="status-item">
          <span className={`status-dot ${isFocused ? 'active' : 'idle'}`} />
          <strong>Editor:</strong>{' '}
          {isFocused
            ? isComposing
              ? 'Composing Pinyin...'
              : 'Active (Ready to type)'
            : 'Idle (Click to focus)'}
        </span>
        <span className="status-item" data-testid="dictionary-status">
          <span
            className={`status-dot ${
              dictionaryStatus === 'ready' ? 'active' : dictionaryStatus === 'error' ? 'error' : 'idle'
            }`}
          />
          <strong>Dictionary:</strong>{' '}
          {dictionaryStatus === 'ready'
            ? `${entryCount.toLocaleString('en-US')} entries`
            : dictionaryStatus === 'loading'
              ? `Loading...${downloadProgress}`
              : 'Failed to load'}
        </span>
          <span className="status-item" data-testid="text-length">
            <strong>Length:</strong> {committedText.length} characters
          </span>
        <span className="status-hint">
          Supports <kbd>Ctrl+A</kbd>, <kbd>Backspace</kbd>, <kbd>Space</kbd>, <kbd>1-9</kbd>
        </span>
      </div>
    </div>
  );
};
