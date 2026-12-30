export const ACTIVITY_TYPES = [
  { id: 'RUNNING', label: 'Running', color: '#10b981' },
  { id: 'WALKING', label: 'Walking', color: '#06b6d4' },
  { id: 'CYCLING', label: 'Cycling', color: '#3b82f6' },
  { id: 'SWIMMING', label: 'Swimming', color: '#0ea5e9' },
  { id: 'WEIGHT_TRAINING', label: 'Weight Training', color: '#8b5cf6' },
  { id: 'YOGA', label: 'Yoga', color: '#ec4899' },
  { id: 'HIIT', label: 'HIIT', color: '#f59e0b' },
  { id: 'CARDIO', label: 'Cardio', color: '#ef4444' },
  { id: 'STRETCHING', label: 'Stretching', color: '#14b8a6' },
  { id: 'OTHER', label: 'Other', color: '#64748b' },
];

export const formatActivityType = (type) => {
  if (!type) return 'Workout';
  return String(type)
    .replace(/_/g, ' ')
    .toLowerCase()
    .replace(/\b\w/g, (c) => c.toUpperCase());
};

export const getActivityColor = (type) => {
  const match = ACTIVITY_TYPES.find((item) => item.id === type);
  return match ? match.color : '#64748b';
};

export const computeBurnRate = (activity) => {
  const duration = Number(activity?.duration) || 0;
  const calories = Number(activity?.caloriesBurned) || 0;
  if (duration <= 0) return null;
  return (calories / duration).toFixed(1);
};
