// ============================================================================
// Intelligent Phone Model Resolver & Commercial Hardware Marketing Dictionary
// Resolves raw SKU / build numbers (e.g. BVL-N49, V2515, E076B) to genuine commercial names
// ============================================================================
function resolveExactDeviceModel(info = {}) {
  const rawModel = (info.deviceModel || info.modelCode || '').trim();
  const brand = (info.brand || '').trim();
  const manufacturer = (info.manufacturer || '').trim();
  const osVer = (info.osVersion || '').trim();
  const fingerprint = (info.fingerprint || '').trim();
  const product = (info.product || '').trim();
  const hardware = (info.hardware || '').trim();
  const platform = (info.platform || '').toLowerCase();

  const searchStr = `${rawModel} ${info.modelCode || ''} ${brand} ${manufacturer} ${osVer} ${fingerprint} ${product} ${hardware}`.toUpperCase();

  // 1. Honor Models
  if (searchStr.includes('BVL-N49') || searchStr.includes('BVL-AN00') || searchStr.includes('BVL-AN16') || searchStr.includes('BVL-AN20')) {
    return { commercialName: 'Honor Magic6 Pro', modelCode: 'BVL-N49', brand: 'Honor' };
  }
  if (searchStr.includes('BVG-AN00') || searchStr.includes('BVG-N49')) {
    return { commercialName: 'Honor Magic6', modelCode: 'BVG-AN00', brand: 'Honor' };
  }
  if (searchStr.includes('VER-AN00') || searchStr.includes('VER-N49')) {
    return { commercialName: 'Honor Magic V2', modelCode: 'VER-AN00', brand: 'Honor' };
  }
  if (searchStr.includes('PGT-AN00') || searchStr.includes('PGT-N19')) {
    return { commercialName: 'Honor Magic5 Pro', modelCode: 'PGT-N19', brand: 'Honor' };
  }
  if (searchStr.includes('ALI-NX1')) {
    return { commercialName: 'Honor Magic6 Lite', modelCode: 'ALI-NX1', brand: 'Honor' };
  }
  if (searchStr.includes('FNE-AN00') || searchStr.includes('FNE-NX9')) {
    return { commercialName: 'Honor 70', modelCode: 'FNE-NX9', brand: 'Honor' };
  }
  if (searchStr.includes('REA-AN00') || searchStr.includes('REA-NX9')) {
    return { commercialName: 'Honor 90', modelCode: 'REA-NX9', brand: 'Honor' };
  }
  if (searchStr.includes('ELI-AN00') || searchStr.includes('ELI-NX9')) {
    return { commercialName: 'Honor 200', modelCode: 'ELI-NX9', brand: 'Honor' };
  }
  if (searchStr.includes('ELP-AN00') || searchStr.includes('ELP-NX9')) {
    return { commercialName: 'Honor 200 Pro', modelCode: 'ELP-NX9', brand: 'Honor' };
  }
  if (searchStr.includes('ROD-AN00')) {
    return { commercialName: 'Honor 400', modelCode: 'ROD-AN00', brand: 'Honor' };
  }

  // 2. Vivo & iQOO Models
  if (searchStr.includes('V2515')) {
    return { commercialName: 'vivo X300', modelCode: 'V2515', brand: 'vivo' };
  }
  if (searchStr.includes('V2415') || searchStr.includes('V2403')) {
    return { commercialName: 'Vivo V40 5G', modelCode: 'V2415', brand: 'Vivo' };
  }
  if (searchStr.includes('V2418')) {
    return { commercialName: 'Vivo V40e 5G', modelCode: 'V2418', brand: 'Vivo' };
  }
  if (searchStr.includes('V2318')) {
    return { commercialName: 'Vivo V30 5G', modelCode: 'V2318', brand: 'Vivo' };
  }
  if (searchStr.includes('V2327')) {
    return { commercialName: 'Vivo V30e 5G', modelCode: 'V2327', brand: 'Vivo' };
  }
  if (searchStr.includes('V2319')) {
    return { commercialName: 'Vivo V30 Pro', modelCode: 'V2319', brand: 'Vivo' };
  }
  if (searchStr.includes('V2405A') || searchStr.includes('V2413A')) {
    return { commercialName: 'Vivo X200 Pro', modelCode: 'V2413A', brand: 'Vivo' };
  }
  if (searchStr.includes('V2303') || searchStr.includes('V2324A')) {
    return { commercialName: 'Vivo X100 Pro', modelCode: 'V2303', brand: 'Vivo' };
  }
  if (searchStr.includes('I2208') || searchStr.includes('I2209')) {
    return { commercialName: 'iQOO Neo 9 Pro', modelCode: 'I2208', brand: 'iQOO' };
  }
  if (searchStr.includes('I2220')) {
    return { commercialName: 'iQOO 12', modelCode: 'I2220', brand: 'iQOO' };
  }
  if (searchStr.includes('I2301')) {
    return { commercialName: 'iQOO 13', modelCode: 'I2301', brand: 'iQOO' };
  }

  // 3. Samsung Galaxy Models & Build fingerprints
  if (searchStr.includes('E076B') || searchStr.includes('SM-E076B')) {
    return { commercialName: 'Samsung Galaxy F70e 5G', modelCode: 'SM-E076B', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S928') || searchStr.includes('S928')) {
    return { commercialName: 'Samsung Galaxy S24 Ultra', modelCode: 'SM-S928', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S926') || searchStr.includes('S926')) {
    return { commercialName: 'Samsung Galaxy S24+', modelCode: 'SM-S926', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S921') || searchStr.includes('S921')) {
    return { commercialName: 'Samsung Galaxy S24', modelCode: 'SM-S921', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S918') || searchStr.includes('S918')) {
    return { commercialName: 'Samsung Galaxy S23 Ultra', modelCode: 'SM-S918', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S916')) {
    return { commercialName: 'Samsung Galaxy S23+', modelCode: 'SM-S916', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S911')) {
    return { commercialName: 'Samsung Galaxy S23', modelCode: 'SM-S911', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-S908')) {
    return { commercialName: 'Samsung Galaxy S22 Ultra', modelCode: 'SM-S908', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-A556')) {
    return { commercialName: 'Samsung Galaxy A55 5G', modelCode: 'SM-A556', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-A546')) {
    return { commercialName: 'Samsung Galaxy A54 5G', modelCode: 'SM-A546', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-A356')) {
    return { commercialName: 'Samsung Galaxy A35 5G', modelCode: 'SM-A356', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-A346')) {
    return { commercialName: 'Samsung Galaxy A34 5G', modelCode: 'SM-A346', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-A155') || searchStr.includes('SM-A156')) {
    return { commercialName: 'Samsung Galaxy A15', modelCode: 'SM-A156', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-M346')) {
    return { commercialName: 'Samsung Galaxy M34 5G', modelCode: 'SM-M346', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-M146')) {
    return { commercialName: 'Samsung Galaxy M14 5G', modelCode: 'SM-M146', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-F946') || searchStr.includes('SM-F956')) {
    return { commercialName: 'Samsung Galaxy Z Fold', modelCode: rawModel || 'Galaxy Z Fold', brand: 'Samsung' };
  }
  if (searchStr.includes('SM-F731') || searchStr.includes('SM-F741')) {
    return { commercialName: 'Samsung Galaxy Z Flip', modelCode: rawModel || 'Galaxy Z Flip', brand: 'Samsung' };
  }

  // 4. OnePlus Models
  if (searchStr.includes('CPH2581') || searchStr.includes('CPH2583') || searchStr.includes('PJD110')) {
    return { commercialName: 'OnePlus 12', modelCode: 'CPH2581', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2609') || searchStr.includes('CPH2611') || searchStr.includes('PJE110')) {
    return { commercialName: 'OnePlus 12R', modelCode: 'CPH2609', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2449') || searchStr.includes('CPH2447') || searchStr.includes('PHB110')) {
    return { commercialName: 'OnePlus 11', modelCode: 'CPH2449', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2551') || searchStr.includes('PEB10')) {
    return { commercialName: 'OnePlus Open', modelCode: 'CPH2551', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2613')) {
    return { commercialName: 'OnePlus Nord 4', modelCode: 'CPH2613', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2513')) {
    return { commercialName: 'OnePlus Nord 3 5G', modelCode: 'CPH2513', brand: 'OnePlus' };
  }
  if (searchStr.includes('CPH2493') || searchStr.includes('CPH2491')) {
    return { commercialName: 'OnePlus Nord CE 3 Lite', modelCode: 'CPH2491', brand: 'OnePlus' };
  }

  // 5. Xiaomi, Redmi, Poco Models
  if (searchStr.includes('23124RN87I') || searchStr.includes('23124RN87')) {
    return { commercialName: 'Redmi 13C 5G', modelCode: '23124RN87I', brand: 'Xiaomi' };
  }
  if (searchStr.includes('23116PN5BC') || searchStr.includes('23117PN64G')) {
    return { commercialName: 'Xiaomi 14', modelCode: '23117PN64G', brand: 'Xiaomi' };
  }
  if (searchStr.includes('24030PN60G')) {
    return { commercialName: 'Xiaomi 14 Ultra', modelCode: '24030PN60G', brand: 'Xiaomi' };
  }
  if (searchStr.includes('2312DRA50G')) {
    return { commercialName: 'Redmi Note 13 Pro 5G', modelCode: '2312DRA50G', brand: 'Redmi' };
  }
  if (searchStr.includes('2312DRAABG')) {
    return { commercialName: 'Redmi Note 13 Pro+ 5G', modelCode: '2312DRAABG', brand: 'Redmi' };
  }
  if (searchStr.includes('2311DRK48G')) {
    return { commercialName: 'Poco X6 Pro 5G', modelCode: '2311DRK48G', brand: 'Poco' };
  }
  if (searchStr.includes('24053PY09G')) {
    return { commercialName: 'Poco F6', modelCode: '24053PY09G', brand: 'Poco' };
  }

  // 6. Google Pixel Models
  if (searchStr.includes('PIXEL 9 PRO XL')) return { commercialName: 'Google Pixel 9 Pro XL', modelCode: 'Pixel 9 Pro XL', brand: 'Google' };
  if (searchStr.includes('PIXEL 9 PRO')) return { commercialName: 'Google Pixel 9 Pro', modelCode: 'Pixel 9 Pro', brand: 'Google' };
  if (searchStr.includes('PIXEL 9')) return { commercialName: 'Google Pixel 9', modelCode: 'Pixel 9', brand: 'Google' };
  if (searchStr.includes('PIXEL 8 PRO')) return { commercialName: 'Google Pixel 8 Pro', modelCode: 'Pixel 8 Pro', brand: 'Google' };
  if (searchStr.includes('PIXEL 8A')) return { commercialName: 'Google Pixel 8a', modelCode: 'Pixel 8a', brand: 'Google' };
  if (searchStr.includes('PIXEL 8')) return { commercialName: 'Google Pixel 8', modelCode: 'Pixel 8', brand: 'Google' };
  if (searchStr.includes('PIXEL 7 PRO')) return { commercialName: 'Google Pixel 7 Pro', modelCode: 'Pixel 7 Pro', brand: 'Google' };
  if (searchStr.includes('PIXEL 7A')) return { commercialName: 'Google Pixel 7a', modelCode: 'Pixel 7a', brand: 'Google' };
  if (searchStr.includes('PIXEL 7')) return { commercialName: 'Google Pixel 7', modelCode: 'Pixel 7', brand: 'Google' };
  if (searchStr.includes('PIXEL 6')) return { commercialName: 'Google Pixel 6 Series', modelCode: 'Pixel 6', brand: 'Google' };
  if (searchStr.includes('PIXEL FOLD')) return { commercialName: 'Google Pixel Fold', modelCode: 'Pixel Fold', brand: 'Google' };

  // 7. Nothing Models
  if (searchStr.includes('A063')) return { commercialName: 'Nothing Phone (1)', modelCode: 'A063', brand: 'Nothing' };
  if (searchStr.includes('A065')) return { commercialName: 'Nothing Phone (2)', modelCode: 'A065', brand: 'Nothing' };
  if (searchStr.includes('A142P')) return { commercialName: 'Nothing Phone (2a) Plus', modelCode: 'A142P', brand: 'Nothing' };
  if (searchStr.includes('A142')) return { commercialName: 'Nothing Phone (2a)', modelCode: 'A142', brand: 'Nothing' };

  // 8. Motorola Models
  if (searchStr.includes('XT2363') || (searchStr.includes('MOTO') && searchStr.includes('G34'))) {
    return { commercialName: 'Moto G34 5G', modelCode: 'XT2363', brand: 'Motorola' };
  }
  if (searchStr.includes('XT2347') || (searchStr.includes('MOTO') && searchStr.includes('G54'))) {
    return { commercialName: 'Moto G54 5G', modelCode: 'XT2347', brand: 'Motorola' };
  }
  if (searchStr.includes('XT2431') || (searchStr.includes('MOTO') && searchStr.includes('G64'))) {
    return { commercialName: 'Moto G64 5G', modelCode: 'XT2431', brand: 'Motorola' };
  }
  if (searchStr.includes('XT2401')) return { commercialName: 'Motorola Edge 50 Ultra', modelCode: 'XT2401', brand: 'Motorola' };
  if (searchStr.includes('XT2403')) return { commercialName: 'Motorola Edge 50 Pro', modelCode: 'XT2403', brand: 'Motorola' };
  if (searchStr.includes('XT2407')) return { commercialName: 'Motorola Edge 50 Fusion', modelCode: 'XT2407', brand: 'Motorola' };
  if (searchStr.includes('XT2343')) return { commercialName: 'Moto G84 5G', modelCode: 'XT2343', brand: 'Motorola' };

  // 9. Apple Models
  if (searchStr.includes('IPHONE17,2')) return { commercialName: 'iPhone 16 Pro Max', modelCode: 'iPhone17,2', brand: 'Apple' };
  if (searchStr.includes('IPHONE17,1')) return { commercialName: 'iPhone 16 Pro', modelCode: 'iPhone17,1', brand: 'Apple' };
  if (searchStr.includes('IPHONE16,2')) return { commercialName: 'iPhone 15 Pro Max', modelCode: 'iPhone16,2', brand: 'Apple' };
  if (searchStr.includes('IPHONE16,1')) return { commercialName: 'iPhone 15 Pro', modelCode: 'iPhone16,1', brand: 'Apple' };
  if (searchStr.includes('IPHONE15,4')) return { commercialName: 'iPhone 15', modelCode: 'iPhone15,4', brand: 'Apple' };
  if (searchStr.includes('IPHONE15,2')) return { commercialName: 'iPhone 14 Pro', modelCode: 'iPhone15,2', brand: 'Apple' };

  // 10. Linux Desktop
  if (platform === 'linux' || searchStr.includes('LINUX MINT') || searchStr.includes('UBUNTU') || searchStr.includes('ARCH') || searchStr.includes('FEDORA') || searchStr.includes('DEBIAN')) {
    let desktopName = (info.deviceModel && info.deviceModel !== 'PC-x86_64' && info.deviceModel !== 'localhost' && info.deviceModel !== 'Linux Desktop')
      ? info.deviceModel
      : '';
    if (!desktopName) {
      if (searchStr.includes('MINT') || osVer === '22.3' || osVer.startsWith('22.') || osVer.startsWith('21.')) {
        desktopName = 'Linux Mint ' + (osVer || '');
      } else if (searchStr.includes('UBUNTU') || osVer.startsWith('24.04') || osVer.startsWith('22.04')) {
        desktopName = 'Ubuntu ' + (osVer || '');
      } else {
        desktopName = 'Linux Desktop';
      }
    }
    return { commercialName: desktopName.trim(), modelCode: 'PC-x86_64', brand: 'Linux' };
  }
  if (platform === 'windows') {
    return { commercialName: rawModel || 'Windows PC', modelCode: 'PC-Windows', brand: 'Microsoft' };
  }
  if (platform === 'macos') {
    return { commercialName: rawModel || 'Apple Mac', modelCode: 'Mac', brand: 'Apple' };
  }

  // 11. Generic clean fallback
  let clean = rawModel.replace(/localhost/gi, '').trim();
  const cBrand = brand || manufacturer || '';
  if (clean && cBrand && !clean.toLowerCase().includes(cBrand.toLowerCase())) {
    clean = `${cBrand} ${clean}`;
  }
  if (!clean) {
    clean = platform === 'android' ? 'Android Device' : (platform || 'Mobile Device');
  }

  return {
    commercialName: clean,
    modelCode: rawModel || clean,
    brand: cBrand || (platform === 'android' ? 'Android' : 'Unknown')
  };
}

module.exports = { resolveExactDeviceModel };
