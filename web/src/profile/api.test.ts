import type { ApiClient } from '../api/client'
import { uploadAvatar } from './api'

describe('uploadAvatar', () => {
  it('sends the file as multipart form data, in the field "file"', async () => {
    const file = new File(['png'], 'me.png', { type: 'image/png' })
    let sent: unknown = null
    const client = {
      PUT: vi.fn(async (_path: string, options: { bodySerializer: () => unknown }) => {
        sent = options.bodySerializer()
        return { data: { pseudo: 'ana' }, response: new Response(null, { status: 200 }) }
      }),
    } as unknown as ApiClient

    expect(await uploadAvatar(client, file)).toEqual({ pseudo: 'ana' })
    expect(client.PUT).toHaveBeenCalledWith('/me/avatar/', expect.anything())
    expect(sent).toBeInstanceOf(FormData)
    expect((sent as FormData).get('file')).toBe(file)
  })
})
