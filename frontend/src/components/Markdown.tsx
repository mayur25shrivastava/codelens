import ReactMarkdown, { defaultUrlTransform } from 'react-markdown'
import type { Components } from 'react-markdown'
import { CITE_SCHEME, linkifyCitations } from '../lib/citations'

interface Props {
  text: string
  /** Called with the citation number when a [n] marker is clicked. */
  onCite?: (index: number) => void
}

/**
 * Renders model output as markdown. Raw HTML in the text is NOT rendered (react-markdown escapes it), links are
 * limited to safe schemes, and [n] markers become buttons. Safe to call on every streamed token.
 */
export default function Markdown({ text, onCite }: Props) {
  const components: Components = {
    a({ href, children }) {
      if (href?.startsWith(CITE_SCHEME)) {
        const n = Number(href.slice(CITE_SCHEME.length))
        return (
          <button
            type="button"
            onClick={() => onCite?.(n)}
            className="mx-0.5 rounded bg-blue-100 px-1 text-xs font-semibold text-blue-800 hover:bg-blue-200"
            aria-label={`Open source ${n}`}
          >
            {children}
          </button>
        )
      }
      return (
        <a href={href} target="_blank" rel="noopener noreferrer nofollow" className="text-blue-700 underline">
          {children}
        </a>
      )
    },
    pre({ children }) {
      return <pre className="my-2 overflow-x-auto rounded bg-gray-900 p-3 text-sm text-gray-100">{children}</pre>
    },
    code({ className, children }) {
      const isBlock = /language-/.test(className ?? '') || String(children).includes('\n')
      return isBlock ? (
        <code className={className}>{children}</code>
      ) : (
        <code className="rounded bg-gray-100 px-1 font-mono text-[0.9em]">{children}</code>
      )
    },
    p: ({ children }) => <p className="my-1 break-words">{children}</p>,
    ul: ({ children }) => <ul className="my-1 list-disc pl-5">{children}</ul>,
    ol: ({ children }) => <ol className="my-1 list-decimal pl-5">{children}</ol>,
  }
  return (
    <ReactMarkdown
      components={components}
      urlTransform={(url) => (url.startsWith(CITE_SCHEME) ? url : defaultUrlTransform(url))}
    >
      {linkifyCitations(text)}
    </ReactMarkdown>
  )
}
