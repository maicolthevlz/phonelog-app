import { ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { ScreenHeader, Txt } from '../components';
import policy from '../privacyPolicy.json';
import { space, useTheme } from '../theme';

/**
 * La política de privacidad, dentro de la app y sin conexión.
 *
 * Es el mismo texto que se publica en la web: lo genera `scripts/privacy-html.mjs` a partir
 * de `privacyPolicy.json`.
 */
export function PrivacyScreen({ onBack }: { onBack: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader title="Privacidad" subtitle={`Actualizada el ${policy.updated}`} onBack={onBack} />
      </View>
      <ScrollView contentContainerStyle={styles.body}>
        <Txt token="rowTitle">{policy.title}</Txt>
        <Txt token="body" tone="text2">
          {policy.summary}
        </Txt>
        {policy.sections.map(section => (
          <View key={section.title} style={styles.section}>
            <Txt token="subStrong" heading>
              {section.title}
            </Txt>
            {section.paragraphs.map(text => (
              <Txt key={text} token="body" tone="text2">
                {text}
              </Txt>
            ))}
          </View>
        ))}
        <View style={styles.section}>
          <Txt token="subStrong" heading>
            Contacto
          </Txt>
          <Txt token="body" tone="text2">
            {policy.contact}
          </Txt>
        </View>
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    paddingBottom: space.lg,
  },
  body: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxxl,
    gap: space.md,
  },
  section: {
    marginTop: space.xl,
    gap: space.md,
  },
});
