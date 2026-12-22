const mockLayer = () => ({
  addTo: jest.fn().mockReturnThis(),
  remove: jest.fn().mockReturnThis(),
  clearLayers: jest.fn().mockReturnThis(),
  bindPopup: jest.fn().mockReturnThis(),
  on: jest.fn().mockReturnThis(),
  setStyle: jest.fn().mockReturnThis(),
  getBounds: jest.fn(() => ({
    isValid: () => true,
  })),
});

const mockMap = () => ({
  setView: jest.fn().mockReturnThis(),
  fitBounds: jest.fn().mockReturnThis(),
  invalidateSize: jest.fn().mockReturnThis(),
  remove: jest.fn(),
  on: jest.fn().mockReturnThis(),
  off: jest.fn().mockReturnThis(),
  addLayer: jest.fn().mockReturnThis(),
  removeLayer: jest.fn().mockReturnThis(),
});

const leaflet = {
  map: jest.fn(() => mockMap()),
  tileLayer: jest.fn(() => mockLayer()),
  featureGroup: jest.fn(() => mockLayer()),
  layerGroup: jest.fn(() => mockLayer()),
  polygon: jest.fn(() => mockLayer()),
  marker: jest.fn(() => mockLayer()),
  circleMarker: jest.fn(() => mockLayer()),
  geoJSON: jest.fn(() => mockLayer()),
  icon: jest.fn(() => ({})),
  divIcon: jest.fn(() => ({})),
  Icon: {
    Default: {
      mergeOptions: jest.fn(),
      prototype: {},
    },
  },
};

export default leaflet;
export const {
  map,
  tileLayer,
  featureGroup,
  layerGroup,
  polygon,
  marker,
  circleMarker,
  geoJSON,
  icon,
  divIcon,
  Icon,
} = leaflet;
