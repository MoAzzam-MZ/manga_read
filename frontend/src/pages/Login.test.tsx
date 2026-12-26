import { describe, expect, it, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { setupServer } from 'msw/node';
import { http, HttpResponse } from 'msw';
import Login from './Login';

const server = setupServer(
  http.post('/api/v1/auth/login', () => {
    return HttpResponse.json({ id: 1, username: 'reader' }, { status: 200 });
  }),
  http.get('/api/v1/auth/csrf', () => {
    return HttpResponse.json({ token: 'test-csrf-token', headerName: 'X-XSRF-TOKEN' }, { status: 200 });
  })
);

describe('Login', () => {
  beforeEach(() => {
    server.listen();
  });

  afterEach(() => {
    server.resetHandlers();
    server.close();
  });

  it('navigates to / on successful login', async () => {
    render(
      <MemoryRouter initialEntries={['/login']}>
        <Routes>
          <Route path="/" element={<div data-testid="page-home">Home</div>} />
          <Route path="/login" element={<Login />} />
        </Routes>
      </MemoryRouter>
    );

    fireEvent.change(screen.getByLabelText('Username'), {
      target: { value: 'reader' },
    });
    fireEvent.change(screen.getByLabelText('Password'), {
      target: { value: 'password123' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    await waitFor(() => {
      expect(screen.getByTestId('page-home')).toBeTruthy();
    });
  });
});
