import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { RatingDisplay, RatingInput } from './Ratings'

function Harness({ initial }: { initial: number | null }) {
  const [value, setValue] = useState(initial)
  return <RatingInput kind="objective" value={value} onChange={setValue} />
}

describe('ratings (specifications.md § 3.5)', () => {
  it('gives a rating, goes back to 0 from the first symbol, and clears to not rated', async () => {
    const user = userEvent.setup()
    render(<Harness initial={null} />)
    expect(screen.getByText('Not rated')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '3 out of 5 stars' }))
    expect(screen.getByText('Objective rating: 3 out of 5')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '1 out of 5 stars' }))
    expect(screen.getByText('Objective rating: 1 out of 5')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '1 out of 5 stars' }))
    expect(screen.getByText('Objective rating: 0 out of 5')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Clear' }))
    expect(screen.getByText('Not rated')).toBeInTheDocument()
  })

  it('shows 0 as a rating, and hides a missing one', () => {
    const { rerender } = render(<RatingDisplay kind="personal" value={0} />)
    expect(screen.getByRole('img', { name: 'Personal rating: 0 out of 5' })).toBeInTheDocument()
    rerender(<RatingDisplay kind="personal" value={null} />)
    expect(screen.queryByRole('img')).toBeNull()
  })
})
