import { render, screen, within } from '@testing-library/react';
import RouteSteps, { walkLabel } from './RouteSteps';
import { stepsFromHol } from '../test/fixtures';

describe('RouteSteps', () => {
  it('afișează pașii în ordine, cu distanța până la pasul următor', () => {
    render(<RouteSteps steps={stepsFromHol} />);

    const list = screen.getByRole('list');
    const items = within(list).getAllByRole('listitem');
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent('Pornește din HOL');
    expect(items[0]).toHaveTextContent('apoi mergi 4 m');
    expect(items[1]).toHaveTextContent('Ieși pe ușă în HOL RECEPTIE și virează la stânga');
    expect(items[1]).toHaveClass('route-step--turn-left');
    expect(items[2]).toHaveTextContent('Ieșirea 1 — ai ajuns în siguranță');
    expect(items[2]).not.toHaveTextContent('apoi mergi');
  });

  it('arată pericolul de lângă fiecare pas, colorat după stare', () => {
    render(<RouteSteps steps={stepsFromHol} />);

    const hazard = screen.getByText('Fum la 3 m în dreapta (BIROU)');
    expect(hazard.closest('p')).toHaveClass('route-step__hazard--smoke');
    expect(screen.getByText('Foc la 9 m în spate (BIROU)').closest('p')).toHaveClass('route-step__hazard--fire');
  });

  it('nu afișează nimic fără pași', () => {
    const { container } = render(<RouteSteps steps={[]} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('rotunjește distanța la metru', () => {
    expect(walkLabel(12.4)).toBe('apoi mergi 12 m');
    expect(walkLabel(0.4)).toBe('apoi mergi mai puțin de 1 m');
    expect(walkLabel(0)).toBeNull();
  });
});
