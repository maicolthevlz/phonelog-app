module.exports = {
  root: true,
  extends: '@react-native',
  rules: {
    // `void promesa` es como se marca aquí una promesa que no se espera a propósito.
    'no-void': 'off',
  },
};
