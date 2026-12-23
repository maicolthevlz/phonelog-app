import {
  daysBetween,
  describeAge,
  isFactoryDate,
  formatBytes,
  formatBytesDelta,
  formatClock,
  formatDuration,
  formatDurationShort,
  formatPercentDelta,
} from '../src/domain/format';

/**
 * El formato es parte de la identidad del producto: mismos separadores, mismo signo
 * menos tipográfico y misma convención de unidades que el prototipo. Estas pruebas fijan
 * ese contrato para que un refactor no cambie lo que lee el usuario.
 */

describe('formatBytes', () => {
  it('usa MB sin decimales por debajo de 1 GB y GB con un decimal a partir de 1 GB', () => {
    expect(formatBytes(842 * 1024 ** 2)).toBe('842 MB');
    expect(formatBytes(1434 * 1024 ** 2)).toBe('1,4 GB');
    expect(formatBytes(39.2 * 1024 ** 3)).toBe('39,2 GB');
  });

  it('escribe los miles con punto y los decimales con coma', () => {
    // Por debajo de 1000 GB la unidad nunca llega a los miles, así que el grupo solo
    // puede aparecer en el entero: 2355 GB → 2.355,0 GB.
    expect(formatBytes(2355 * 1024 ** 3)).toBe('2.355,0 GB');
  });

  it('declara el dato no disponible en lugar de mostrar cero', () => {
    expect(formatBytes(null)).toBe('no disponible');
    expect(formatBytes(undefined)).toBe('no disponible');
    expect(formatBytes(Number.NaN)).toBe('no disponible');
  });
});

describe('formatBytesDelta', () => {
  it('usa el signo menos tipográfico (U+2212), no el guion', () => {
    expect(formatBytesDelta(-(4.6 * 1024 ** 3))).toBe('\u22124,6 GB');
    expect(formatBytesDelta(428 * 1024 ** 2)).toBe('+428 MB');
  });

  it('distingue "sin cambios" de "no disponible"', () => {
    expect(formatBytesDelta(0)).toBe('sin cambios');
    expect(formatBytesDelta(null)).toBe('no disponible');
  });
});

describe('formatDuration', () => {
  it('da horas y minutos con dos dígitos', () => {
    expect(formatDuration(303 * 60000)).toBe('5 h 03 min');
    expect(formatDuration(103 * 60000)).toBe('1 h 43 min');
  });

  it('da minutos por debajo de una hora', () => {
    expect(formatDuration(47 * 60000)).toBe('47 min');
    expect(formatDuration(12 * 1000)).toBe('12 s');
  });

  it('abrevia sin unidad para comparaciones', () => {
    expect(formatDurationShort(303 * 60000)).toBe('5 h 03');
    expect(formatDurationShort(47 * 60000)).toBe('47 min');
    expect(formatDurationShort(null)).toBe('—');
  });
});

describe('formatPercentDelta', () => {
  it('añade signo y redondea', () => {
    expect(formatPercentDelta(103 / 58 - 1)).toBe('+78%');
    expect(formatPercentDelta(-0.08)).toBe('\u22128%');
    expect(formatPercentDelta(0)).toBe('0%');
  });
});

describe('fechas', () => {
  const now = new Date(2026, 7, 13, 20, 17);

  it('no toma por actualización la fecha que traen las apps de fábrica', () => {
    expect(isFactoryDate('2009-01-01T00:00:00Z')).toBe(true);
    expect(isFactoryDate('2024-05-01T00:00:00Z')).toBe(false);
  });

  it('describe la edad en días', () => {
    expect(daysBetween(new Date(2026, 7, 6).toISOString(), now.toISOString())).toBe(7);
    expect(describeAge(now.toISOString(), now.toISOString())).toBe('hoy');
    expect(describeAge(new Date(2026, 7, 12).toISOString(), now.toISOString())).toBe('ayer');
    expect(describeAge(new Date(2026, 7, 6).toISOString(), now.toISOString())).toBe(
      'hace 7 días',
    );
    expect(describeAge(new Date(2026, 1, 13).toISOString(), now.toISOString())).toBe('hace 5 meses');
    expect(describeAge(new Date(2023, 7, 13).toISOString(), now.toISOString())).toBe('hace 3 años');
  });

  it('escribe la hora local', () => {
    expect(formatClock(now.toISOString())).toBe('20:17');
  });
});
