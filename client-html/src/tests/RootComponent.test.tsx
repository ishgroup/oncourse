/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import * as React from 'react';
import RootComponent from '../js/RootComponent';
import '@testing-library/jest-dom';

class OuterErrorBoundary extends React.Component<{ children: React.ReactNode }, { error: Error }> {
  state = { error: null };

  static getDerivedStateFromError(error: Error) {
    return { error };
  }

  render() {
    return this.state.error ? <div>Outer boundary: {this.state.error.message}</div> : this.props.children;
  }
}

const Thrower = () => {
  throw new Error('render failed');
};

describe('RootComponent', () => {
  beforeEach(() => {
    // React and React Router log caught render errors
    jest.spyOn(console, 'error').mockImplementation(() => {});
    jest.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  it('passes render errors to the outer error boundary instead of the router error page', () => {
    render(
      <OuterErrorBoundary>
        <RootComponent>
          <Thrower />
        </RootComponent>
      </OuterErrorBoundary>
    );

    expect(screen.getByText('Outer boundary: render failed')).toBeInTheDocument();
    expect(screen.queryByText(/Unexpected Application Error/)).not.toBeInTheDocument();
  });
});
