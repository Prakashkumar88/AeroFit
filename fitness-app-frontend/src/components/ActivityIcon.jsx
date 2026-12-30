import React from 'react';

const ActivityIcon = ({ type, size = 20 }) => {
  const common = {
    width: size,
    height: size,
    viewBox: '0 0 24 24',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 2,
    strokeLinecap: 'round',
    strokeLinejoin: 'round',
    'aria-hidden': 'true',
  };

  switch (type) {
    case 'RUNNING':
      return (
        <svg {...common}>
          <path d="M4 16v-2a2 2 0 1 1 4 0v2" />
          <path d="M12 14v2" />
          <path d="M16 12v4" />
          <path d="M13 6.5a2.5 2.5 0 0 1 5 0V8" />
          <path d="M2 22h20" />
        </svg>
      );
    case 'WALKING':
      return (
        <svg {...common}>
          <path d="M13 4a1 1 0 1 0-2 0 1 1 0 0 0 2 0zM6 15l2.5-3.5L12 15l3.5-3.5L18 15" />
          <path d="M3 22h18" />
        </svg>
      );
    case 'CYCLING':
      return (
        <svg {...common}>
          <circle cx="5.5" cy="17.5" r="3.5" />
          <circle cx="18.5" cy="17.5" r="3.5" />
          <path d="M15 6a2 2 0 1 0 0-4 2 2 0 0 0 0 4zm-3 11.5V14l-3-3 4-3 2 3h4" />
        </svg>
      );
    case 'SWIMMING':
      return (
        <svg {...common}>
          <path d="M2 6c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1" />
          <path d="M2 12c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1" />
          <path d="M2 18c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1" />
        </svg>
      );
    case 'WEIGHT_TRAINING':
      return (
        <svg {...common}>
          <path d="M6 4h12M6 20h12M12 4v16M3 8h6M3 16h6M15 8h6M15 16h6" />
        </svg>
      );
    case 'YOGA':
      return (
        <svg {...common}>
          <circle cx="12" cy="5" r="2" />
          <path d="M12 7c-2 0-4.5 1-4.5 3 0 2 1.5 3 4.5 3s4.5-1 4.5-3c0-2-2.5-3-4.5-3zM5 17c0-2.5 3-4 7-4s7 1.5 7 4-3 3-7 3-7-.5-7-3z" />
        </svg>
      );
    case 'HIIT':
      return (
        <svg {...common}>
          <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2" />
        </svg>
      );
    case 'CARDIO':
      return (
        <svg {...common}>
          <path d="M22 12h-4l-3 9L9 3l-3 9H2" />
        </svg>
      );
    case 'STRETCHING':
      return (
        <svg {...common}>
          <circle cx="18" cy="6" r="2" />
          <path d="M4 22V15c0-1.5 1-2.5 2.5-2.5H12l3-4V6" />
          <path d="M11 12.5V17l-3 4" />
        </svg>
      );
    default:
      return (
        <svg {...common}>
          <circle cx="12" cy="12" r="10" />
          <path d="M8 12h8M12 8v8" />
        </svg>
      );
  }
};

export default ActivityIcon;
