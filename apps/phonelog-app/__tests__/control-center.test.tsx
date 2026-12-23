import React from 'react';
import { Alert, TextInput } from 'react-native';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import { ControlCenterScreen } from '../src/ui/screens/ControlCenterScreen';
import { lostGroups } from '../src/ui/control/CleanerPanel';
import { ChipRow, PrimaryButton, QuietButton, Txt } from '../src/ui/components';
import { expansionSource, type CleanFile } from '../src/platform/expansionSource';

jest.setTimeout(30000);

jest.mock('react-native-safe-area-context', () => ({
  useSafeAreaInsets: () => ({ top: 0, left: 0, right: 0, bottom: 0 }),
}));

const mockState = {
  heads: [],
  recent: [{ apps: [{ packageName: 'com.a', label: 'Alfa', foregroundMillis: 1 }] }],
  sourceKind: 'native',
};
const mockReload = jest.fn();
jest.mock('../src/state/AppStateProvider', () => ({
  useApp: () => ({ state: mockState, reload: mockReload }),
}));

const file = (over: Partial<CleanFile>): CleanFile => ({
  id: 'a', name: 'foto.jpg', bytes: 100, modified: null, kind: 'Imágenes', group: null,
  duplicate: false, old: false, large: false, ...over,
});

const PREVIEW = {
  token: 'huella', count: 90, toAdd: 60, changes: 4, experiments: 1, from: '2026-01-01T00:00:00Z',
  to: '2026-03-01T00:00:00Z', model: 'Pixel', encrypted: true, legacy: false, message: 'Archivo íntegro.',
};

jest.mock('../src/platform/expansionSource', () => {
  const real = jest.requireActual('../src/platform/expansionSource');
  const rows = { storage: [], habits: [], updates: [], radar: [], weekly: [], monthly: [], chronicle: [] };
  return {
    ...real,
    expansionSource: {
      analyze: jest.fn(async () => ({ ...rows, snapshots: 12, observedDays: 3, from: null, to: null })),
      experiments: jest.fn(async () => []),
      startExperiment: jest.fn(async () => []),
      updateExperiment: jest.fn(async () => []),
      operations: jest.fn(async () => []),
      ask: jest.fn(async () => [{ title: 'No he entendido la pregunta', detail: 'Prueba con una app', packageName: null }]),
      pickFiles: jest.fn(),
      deleteFiles: jest.fn(async () => ({ message: '1 de 1 archivos eliminados y comprobados.' })),
      trashFiles: jest.fn(),
      security: jest.fn(),
      exportArchive: jest.fn(async () => ({ message: 'Copia guardada y comprobada' })),
      previewArchive: jest.fn(async () => ({ cancelled: true })),
      unlockArchive: jest.fn(),
      restoreArchive: jest.fn(async () => ({ message: '60 capturas añadidas' })),
      discardArchive: jest.fn(async () => ({})),
      cancelTask: jest.fn(async () => ({})),
      onProgress: jest.fn(() => () => {}),
    },
  };
});
const native = expansionSource as jest.Mocked<typeof expansionSource>;

let tree: ReactTestRenderer;

async function mount() {
  await act(async () => {
    tree = create(<ControlCenterScreen onBack={() => {}} onTimeMachine={() => {}} />);
  });
}
const buttons = () => [...tree.root.findAllByType(PrimaryButton), ...tree.root.findAllByType(QuietButton)];
const button = (label: string) => buttons().find(node => node.props.label === label);
async function press(label: string) {
  const target = button(label);
  if (!target?.props.onPress) {
    throw new Error(`«${label}» no está o está apagado`);
  }
  await act(async () => {
    target.props.onPress();
  });
}
async function chip(label: string) {
  const row = tree.root.findAllByType(ChipRow).find(node => node.props.options.includes(label));
  await act(async () => {
    row!.props.onChange(label);
  });
}
async function type(label: string, text: string) {
  const input = tree.root.findAllByType(TextInput).find(node => node.props.accessibilityLabel === label);
  await act(async () => {
    input!.props.onChangeText(text);
  });
}
async function check(name: string) {
  const row = tree.root.findAll(
    node => node.props.accessibilityRole === 'checkbox' && String(node.props.accessibilityLabel).startsWith(name),
  )[0];
  await act(async () => {
    row!.props.onPress();
  });
}
const text = () => tree.root.findAllByType(Txt).map(node => [node.props.children].flat().join('')).join(' ');

let alert: jest.SpyInstance;
/** Pulsa un botón del último diálogo. */
async function answer(label: string) {
  const options = alert.mock.calls[alert.mock.calls.length - 1][2] as { text: string; onPress?: () => void }[];
  await act(async () => {
    options.find(option => option.text === label)!.onPress?.();
  });
}

beforeEach(() => {
  alert = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
});
afterEach(() => {
  act(() => tree?.unmount());
  alert.mockRestore();
  jest.clearAllMocks();
});

it('carga el informe del motor y dice cuánto se observó', async () => {
  await mount();
  expect(native.analyze).toHaveBeenCalledTimes(1);
  expect(text()).toContain('12 capturas en 3 días');
  expect(text()).toContain('No hay resultados');
});

it('un fallo al analizar se enseña en lugar de quedarse leyendo para siempre', async () => {
  native.analyze.mockRejectedValueOnce(new Error('base ocupada'));
  await mount();
  expect(text()).toContain('base ocupada');
});

describe('limpieza', () => {
  const copies = [
    file({ id: 'original', name: 'original.jpg', group: 0 }),
    file({ id: 'copia', name: 'copia.jpg', group: 0, duplicate: true }),
  ];
  beforeEach(() => {
    native.pickFiles.mockResolvedValue({ files: copies, warnings: [], duplicateBytes: 100, message: 'ok' });
  });

  it('no marca nada por su cuenta y no borra sin confirmar', async () => {
    await mount();
    await chip('Limpieza');
    await press('Analizar una carpeta');
    expect(text()).toContain('Nada seleccionado');
    expect(button('Eliminar para siempre')!.props.onPress).toBeUndefined();

    await check('copia.jpg');
    await press('Eliminar para siempre');
    expect(native.deleteFiles).not.toHaveBeenCalled();
    expect(alert.mock.calls[0][1]).not.toContain('Atención');

    await answer('Eliminar');
    expect(native.deleteFiles).toHaveBeenCalledWith(['copia']);
    expect(text()).toContain('eliminados y comprobados');
  });

  it('avisa si se eligen todas las copias de un archivo', async () => {
    await mount();
    await chip('Limpieza');
    await press('Analizar una carpeta');
    await check('copia.jpg');
    await check('original.jpg');
    await press('Eliminar para siempre');
    expect(alert.mock.calls[0][1]).toContain('no quedará ninguna');
  });

  it('cuenta los contenidos que desaparecerían', () => {
    expect(lostGroups(copies, new Set(['copia']))).toBe(0);
    expect(lostGroups(copies, new Set(['copia', 'original']))).toBe(1);
    expect(lostGroups([file({})], new Set(['a']))).toBe(0);
  });
});

describe('Life Archive', () => {
  it('cancelar el selector no ofrece restaurar', async () => {
    await mount();
    await press('Elegir archivo');
    expect(button('Restaurar')).toBeUndefined();
    expect(native.restoreArchive).not.toHaveBeenCalled();
  });

  it('una copia cifrada pide la contraseña, y solo restaura tras confirmar', async () => {
    native.previewArchive.mockRejectedValueOnce(
      Object.assign(new Error('Cifrado'), { code: 'E_ARCHIVE_PASSWORD_REQUIRED' }),
    );
    native.unlockArchive.mockRejectedValueOnce(
      Object.assign(new Error('La contraseña no es correcta'), { code: 'E_ARCHIVE_WRONG_PASSWORD' }),
    );
    native.unlockArchive.mockResolvedValueOnce(PREVIEW);
    await mount();
    await press('Elegir archivo');
    expect(text()).toContain('Esa copia está cifrada');

    await type('Contraseña para abrir la copia', 'mala');
    await press('Abrir copia');
    expect(text()).toContain('no es correcta');

    await type('Contraseña para abrir la copia', 'buena');
    await press('Abrir copia');
    expect(text()).toContain('60 no están en este teléfono');

    await press('Restaurar');
    expect(native.restoreArchive).not.toHaveBeenCalled();
    await answer('Restaurar');
    expect(native.restoreArchive).toHaveBeenCalledWith('huella');
    expect(mockReload).toHaveBeenCalledTimes(1);
  });

  it('no deja guardar con una contraseña corta o mal repetida', async () => {
    await mount();
    await chip('Con contraseña');
    expect(button('Guardar copia')!.props.onPress).toBeUndefined();
    await type('Contraseña de la copia', 'una larga');
    await type('Repite la contraseña', 'otra larga');
    expect(button('Guardar copia')!.props.onPress).toBeUndefined();
    await type('Repite la contraseña', 'una larga');
    await press('Guardar copia');
    expect(native.exportArchive).toHaveBeenCalledWith('una larga');
  });

  it('al salir descarta la vista previa', async () => {
    await mount();
    await act(async () => tree.unmount());
    expect(native.discardArchive).toHaveBeenCalled();
  });
});

it('seguridad enseña lo que no pudo leer y trata el primer análisis como referencia', async () => {
  native.security.mockResolvedValue({ apps: [], history: [], failures: ['com.x: SecurityException'], message: 'No es un antivirus.' });
  await mount();
  await chip('Seguridad');
  await press('Analizar mis apps');
  expect(text()).toContain('1 sin poder leer');
  expect(text()).toContain('El primer análisis es la referencia');
});

it('las preguntas van al motor local y lo no entendido se dice', async () => {
  await mount();
  await chip('Análisis');
  await chip('Preguntar');
  await type('Pregunta a PHONELOG', '¿Quién me espía?');
  await press('Preguntar');
  expect(native.ask).toHaveBeenCalledWith('¿Quién me espía?');
  expect(text()).toContain('No he entendido la pregunta');
});

it('un experimento se crea con la app elegida y la medida pedida', async () => {
  await mount();
  await chip('Análisis');
  await chip('Experimentos');
  await press('Nuevo experimento');
  const row = tree.root.findAll(node => node.props.title === 'Alfa' && node.props.onPress)[0]!;
  await act(async () => row.props.onPress());
  await chip('Espacio ocupado');
  await type('Nombre del experimento', ' Menos fotos ');
  await press('Empezar');
  expect(native.startExperiment).toHaveBeenCalledWith('com.a', 'Menos fotos', 'STORAGE');
});
