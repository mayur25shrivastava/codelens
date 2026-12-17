import type { Citation, Message } from '../api/client'
import CitationChip from './CitationChip'
import Markdown from './Markdown'

interface Props {
  message: Message
  streaming?: boolean
  onOpenCitation?: (c: Citation) => void
}

export default function MessageBubble({ message, streaming = false, onOpenCitation }: Props) {
  const isUser = message.role === 'user'
  const refusal = message.content.toLowerCase().startsWith("i couldn't find this in the indexed code")
  const onCite = (n: number) => {
    const c = message.citations.find((x) => x.index === n)
    if (c) onOpenCitation?.(c)
  }
  return (
    <div className={`flex ${isUser ? 'justify-end' : 'justify-start'}`}>
      <div className={`max-w-[90%] rounded-lg px-3 py-2 ${isUser ? 'bg-blue-600 text-white' : 'border bg-white'}`}>
        {isUser ? (
          <p className="whitespace-pre-wrap break-words">{message.content}</p>
        ) : (
          <Markdown text={message.content} onCite={onCite} />
        )}
        {streaming && message.content === '' && <p className="text-sm text-gray-500">Thinking...</p>}
        {streaming && message.content !== '' && (
          <span className="inline-block h-4 w-1.5 animate-pulse bg-gray-400 align-middle" aria-hidden="true" />
        )}
        {!isUser && message.citations.length > 0 && (
          <div className="mt-2 flex flex-wrap gap-1" aria-label="Sources">
            {message.citations.map((c) => (
              <CitationChip key={c.index} citation={c} onOpen={onOpenCitation} />
            ))}
          </div>
        )}
        {!isUser && message.status === 'CANCELLED' && <p className="mt-2 text-xs text-gray-500">Stopped.</p>}
        {!isUser && message.status === 'FAILED' && (
          <p className="mt-2 text-xs text-red-700">This answer was interrupted by an error.</p>
        )}
        {!isUser && !streaming && message.status === 'COMPLETE' && message.grounded === false && !refusal && (
          <p className="mt-2 text-xs text-amber-700">No valid sources were cited, so treat this answer as unverified.</p>
        )}
      </div>
    </div>
  )
}
