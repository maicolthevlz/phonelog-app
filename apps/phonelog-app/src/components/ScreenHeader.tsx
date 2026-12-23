import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Sans } from './Text';

/**
 * Cabecera de pantalla. En el prototipo es `position: sticky`; en la app queda fija
 * fuera del scroll, que es la traducción directa y no cuesta layout.
 */

interface ScreenHeaderProps {
  title: string;
  children?: ReactNode;
}

export function ScreenHeader({ title, children }: ScreenHeaderProps) {
  return (
    <View style={styles.header}>
      <Sans token="screenTitle" tone="text">
        {title}
      </Sans>
      {children ? <View style={styles.tools}>{children}</View> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  header: {
    zIndex: 2,
    backgroundColor: color.bg,
    paddingHorizontal: space.screen,
    paddingTop: space.screen,
    paddingBottom: 12,
    borderBottomWidth: hairline,
    borderBottomColor: color.lineSoft,
  },
  tools: {
    marginTop: space.lg,
  },
});
