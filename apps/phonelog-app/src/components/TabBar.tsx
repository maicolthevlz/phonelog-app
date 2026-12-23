import { Pressable, StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Mono } from './Text';

/**
 * Navegación inferior. Dos variantes del prototipo:
 *
 *  - `tabs`: cuatro pestañas con glifo y marca superior (la del producto);
 *  - `tiempo`: pestañas con un carril temporal que sitúa el historial entre el pasado
 *    y ahora.
 */

export type NavVariant = 'tabs' | 'tiempo';

export interface TabDefinition {
  key: string;
  label: string;
  glyph: string;
}

interface TabBarProps {
  variant?: NavVariant;
  tabs: TabDefinition[];
  activeKey: string;
  onSelect: (key: string) => void;
  /** Sello del carril temporal (`OBSERVADO 20:17`), solo en la variante `tiempo`. */
  stamp?: string;
}

export function TabBar({ variant = 'tabs', tabs, activeKey, onSelect, stamp }: TabBarProps) {
  if (variant === 'tiempo') {
    return (
      <View style={styles.tiempo}>
        <View style={styles.tiempoRow}>
          {tabs.map(tab => {
            const active = tab.key === activeKey;
            return (
              <Pressable
                key={tab.key}
                onPress={() => onSelect(tab.key)}
                accessibilityRole="tab"
                accessibilityState={{ selected: active }}
                style={styles.tiempoItem}
              >
                <Mono token="monoMicroWide" tone={active ? 'brass' : 'faint2'}>
                  {tab.label}
                </Mono>
                <View
                  style={[
                    styles.tiempoRail,
                    { backgroundColor: active ? color.brass : color.lineRail },
                  ]}
                />
              </Pressable>
            );
          })}
        </View>
        <View style={styles.tiempoFooter}>
          <Mono token="tab" tone="ghost">
            PASADO
          </Mono>
          <Mono token="tab" tone="ghost">
            {stamp ?? ''}
          </Mono>
          <Mono token="tab" tone="ghost">
            AHORA
          </Mono>
        </View>
      </View>
    );
  }

  return (
    <View style={styles.tabs}>
      {tabs.map(tab => {
        const active = tab.key === activeKey;
        return (
          <Pressable
            key={tab.key}
            onPress={() => onSelect(tab.key)}
            accessibilityRole="tab"
            accessibilityState={{ selected: active }}
            style={[styles.tab, active && styles.tabActive]}
          >
            <Mono token="tabGlyph" tone={active ? 'brass' : 'faint2'}>
              {tab.glyph}
            </Mono>
            <Mono token="tab" tone={active ? 'brass' : 'faint2'}>
              {tab.label}
            </Mono>
          </Pressable>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  tabs: {
    flexDirection: 'row',
    borderTopWidth: hairline,
    borderTopColor: color.line,
    backgroundColor: color.bg,
  },
  tab: {
    flex: 1,
    minHeight: 60,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 7,
    borderTopWidth: 2,
    borderTopColor: 'transparent',
  },
  tabActive: {
    borderTopColor: color.brass,
  },
  tiempo: {
    paddingHorizontal: space.lg + 2,
    paddingTop: 12,
    paddingBottom: space.lg,
    borderTopWidth: hairline,
    borderTopColor: color.line,
    backgroundColor: color.bg,
    gap: 9,
  },
  tiempoRow: {
    flexDirection: 'row',
  },
  tiempoItem: {
    flex: 1,
    minHeight: 44,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  tiempoRail: {
    width: '100%',
    height: 3,
  },
  tiempoFooter: {
    flexDirection: 'row',
    justifyContent: 'space-between',
  },
});
