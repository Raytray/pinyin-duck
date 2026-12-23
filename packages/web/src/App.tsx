import React, { useRef } from 'react';
import { usePinyinDuck } from './hooks/usePinyinDuck';
import { Toolbar } from './components/Toolbar';
import { Editor } from './components/Editor';
import './styles/app.css';

export const App: React.FC = () => {
  const { script, toggleScript, committedText, clearAll, dictionary, textarea, compositionBuffer, popup } =
    usePinyinDuck({ pageSize: 5 });
  const textareaRef = useRef<HTMLTextAreaElement>(null);

  const retryDictionary = () => {
    // The button goes away with the error, so give the focus back to the editor.
    textareaRef.current?.focus();
    dictionary.retry();
  };

  return (
    // data-bigrams says whether Sentence candidates score with the bigram table yet, for tests
    // that pin candidates to wait on; it changes nothing on screen.
    <div className="app-shell" data-bigrams={dictionary.bigramStatus}>
      <div className="app-backdrop-duck" />

      <Toolbar
        script={script}
        onToggleScript={toggleScript}
        committedText={committedText}
        onClearText={clearAll}
      />

      <main className="main-content">
        <div className="content-container">
          {dictionary.status === 'error' && (
            <div className="dictionary-error" role="alert">
              <strong>Could not load the dictionary.</strong>
              <p>Check your connection and try again. If that doesn’t help, reload the page.</p>
              {/* The technical reason is for developers; a release build leaves it in the console. */}
              {import.meta.env.DEV && <span>{dictionary.error}</span>}
              <button type="button" onClick={retryDictionary}>
                Retry
              </button>
            </div>
          )}
          <Editor
            committedText={committedText}
            compositionBuffer={compositionBuffer}
            textareaRef={textareaRef}
            textarea={textarea}
            dictionary={dictionary}
            popup={popup}
          />
        </div>
      </main>

    </div>
  );
};

export default App;
