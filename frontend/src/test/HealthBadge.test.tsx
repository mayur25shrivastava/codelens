import { render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, describe, expect, it, vi } from 'vitest'
import HealthBadge from '../components/HealthBadge'

function renderBadge() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <HealthBadge />
    </QueryClientProvider>,
  )
}

describe('HealthBadge', () => {
  afterEach(() => vi.restoreAllMocks())

  it('shows backend status when the API responds UP', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ status: 'UP', version: '0.1.0', db: 'UP' }), { status: 200 }),
    )
    renderBadge()
    expect(await screen.findByRole('status')).toHaveTextContent('Backend UP')
    expect(screen.getByRole('status')).toHaveTextContent('DB UP')
  })

  it('shows an unreachable message when the API fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ code: 'INTERNAL_ERROR', message: 'boom' }), { status: 500 }),
    )
    renderBadge()
    expect(await screen.findByText('Backend unreachable')).toBeInTheDocument()
  })
})
