import { useMemo, useState } from 'react'
import type { TreeNode } from '../api/client'

interface Props {
  root: TreeNode
  selectedPath: string | null
  onOpen: (path: string) => void
}

function ancestors(path: string | null): string[] {
  if (!path) return []
  const parts = path.split('/')
  return parts.slice(0, -1).map((_, i) => parts.slice(0, i + 1).join('/'))
}

export default function FileTree({ root, selectedPath, onOpen }: Props) {
  const [opened, setOpened] = useState<Set<string>>(new Set())
  // Directories holding the selected file are always expanded, so a clicked citation is visible in the tree.
  const forced = useMemo(() => new Set(ancestors(selectedPath)), [selectedPath])

  function toggle(path: string) {
    setOpened((prev) => {
      const next = new Set(prev)
      if (next.has(path)) next.delete(path)
      else next.add(path)
      return next
    })
  }

  function render(node: TreeNode, depth: number) {
    const pad = { paddingLeft: `${depth * 12 + 4}px` }
    if (node.type === 'dir') {
      const open = opened.has(node.path) || forced.has(node.path)
      return (
        <li key={node.path}>
          <button
            type="button"
            style={pad}
            aria-expanded={open}
            onClick={() => toggle(node.path)}
            className="flex w-full items-center gap-1 py-0.5 text-left text-sm hover:bg-gray-100"
          >
            <span aria-hidden="true">{open ? '▾' : '▸'}</span>
            <span className="truncate">{node.name}</span>
          </button>
          {open && <ul>{(node.children ?? []).map((c) => render(c, depth + 1))}</ul>}
        </li>
      )
    }
    const selected = node.path === selectedPath
    return (
      <li key={node.path}>
        <button
          type="button"
          style={pad}
          aria-current={selected ? 'true' : undefined}
          onClick={() => onOpen(node.path)}
          className={`block w-full truncate py-0.5 pl-4 text-left font-mono text-xs hover:bg-gray-100 ${
            selected ? 'bg-blue-100 font-semibold' : ''
          }`}
          title={node.path}
        >
          {node.name}
        </button>
      </li>
    )
  }

  if (!root.children || root.children.length === 0) {
    return <p className="text-sm text-gray-500">No files were indexed.</p>
  }
  return <ul aria-label="Files">{root.children.map((c) => render(c, 0))}</ul>
}
