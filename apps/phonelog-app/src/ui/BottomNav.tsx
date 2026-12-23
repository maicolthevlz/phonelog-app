import { StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Press, Txt } from './components';
import { UiIcon, type UiIconName } from './icons/UiIcon';
import { space, useTheme } from './theme';

/**
 * Navegación inferior de cinco destinos.
 *
 * El destino activo se marca con el icono relleno en coral y la etiqueta en coral; el
 * resto va en trazo gris. El relleno inferior sale de la safe area real, así que no se
 * solapa con la barra de gestos.
 */

export type NavTab = 'home' | 'apps' | 'space' | 'history' | 'settings';

interface TabDefinition {
  key: NavTab;
  label: string;
  icon: UiIconName;
}

export const NAV_TABS: readonly TabDefinition[] = [
  { key: 'home', label: 'Inicio', icon: 'home' },
  { key: 'apps', label: 'Apps', icon: 'apps' },
  { key: 'space', label: 'Espacio', icon: 'storage' },
  { key: 'history', label: 'Historial', icon: 'history' },
  { key: 'settings', label: 'Ajustes', icon: 'settings' },
];

export function BottomNav({
  active,
  onSelect,
}: {
  active: NavTab;
  onSelect: (tab: NavTab) => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();

  return (
    <View
      style={[
        styles.bar,
        {
          backgroundColor: theme.surface,
          borderTopColor: theme.line,
          paddingBottom: Math.max(insets.bottom, space.md),
        },
      ]}
    >
      {NAV_TABS.map(tab => {
        const selected = tab.key === active;
        return (
          <Press
            key={tab.key}
            onPress={() => onSelect(tab.key)}
            accessibilityRole="tab"
            accessibilityLabel={tab.label}
            selected={selected}
            style={styles.tab}
          >
            <View style={styles.tabInner}>
              <UiIcon
                name={tab.icon}
                size={22}
                color={selected ? theme.coral : theme.text2}
                strokeWidth={selected ? 2.2 : 1.9}
                filled={selected}
              />
              <Txt token="tab" tone={selected ? 'coral' : 'text2'} numberOfLines={1}>
                {tab.label}
              </Txt>
            </View>
          </Press>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    flexDirection: 'row',
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingTop: space.md,
  },
  tab: {
    flex: 1,
  },
  tabInner: {
    alignItems: 'center',
    gap: 3,
  },
});
