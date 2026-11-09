// What counts as a food place, in one list shared by the Overpass query, the map-tile
// reader, the baker (bake/bake.py mirrors it) and the Type filter. Wide on purpose
// (Jim, 2026-11-07: "don't be too narrow" — a Späti that sells food is a food place):
// eating and drinking places, then the shops people buy food from.

/** amenity= values that are places to eat or drink. */
export const FOOD_AMENITIES = ['restaurant', 'cafe', 'fast_food', 'bar', 'pub', 'biergarten', 'food_court', 'ice_cream', 'nightclub', 'marketplace'];
/** shop= values that sell food or drink. */
export const FOOD_SHOPS = ['bakery', 'pastry', 'deli', 'confectionery', 'chocolate', 'convenience', 'kiosk', 'supermarket', 'greengrocer', 'butcher', 'cheese', 'seafood', 'wine', 'alcohol', 'beverages', 'coffee', 'tea', 'health_food', 'frozen_food', 'food', 'farm', 'spices', 'dairy', 'nuts'];

/** kind → label, in the order the Type filter shows them. */
export const KINDS = {
  restaurant: 'Restaurant', cafe: 'Café', fast_food: 'Fast food', bar: 'Bar', pub: 'Pub',
  biergarten: 'Beer garden', nightclub: 'Club', food_court: 'Food court', ice_cream: 'Ice cream', marketplace: 'Market',
  bakery: 'Bakery', pastry: 'Pastry shop', deli: 'Deli', confectionery: 'Confectionery', chocolate: 'Chocolate shop',
  convenience: 'Convenience store', kiosk: 'Kiosk', supermarket: 'Supermarket', greengrocer: 'Greengrocer', butcher: 'Butcher',
  cheese: 'Cheese shop', seafood: 'Fishmonger', wine: 'Wine shop', alcohol: 'Drinks shop', beverages: 'Beverages shop',
  coffee: 'Coffee roaster', tea: 'Tea shop', health_food: 'Health food', frozen_food: 'Frozen food', food: 'Food shop',
  farm: 'Farm shop', spices: 'Spice shop', dairy: 'Dairy', nuts: 'Nuts and dried fruit',
};

/** The Type filter's two rows. */
export const KIND_GROUPS = [
  { label: 'Eat & drink', kinds: FOOD_AMENITIES },
  { label: 'Shops', kinds: FOOD_SHOPS },
];

export const SHOP_KINDS = new Set(FOOD_SHOPS);
